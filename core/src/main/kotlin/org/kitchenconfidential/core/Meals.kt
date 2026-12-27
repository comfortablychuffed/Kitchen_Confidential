// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/**
 * What a recipe is for, so "make now" at dinner time doesn't offer taco seasoning and lemon curd.
 * The recipe's own tags decide when they say; then its title; then what's in it.
 */
object Meals {
    private fun re(s: String) = Regex("\\b(?:$s)\\b")

    private val notDessertPie = re("shepherd'?s?|pot|cottage|pizza|tamale|chicken|meat|beef|turkey|fish|frito|spinach|vegetable|cheeseburger|steak|pork|taco|potato|tomato|hot dog|cabbage|leek|onion|savory|savoury|hamburger|spaghetti|mushroom|guinness")
    private val drink = re("cocktails?|mocktails?|margaritas?|mojitos?|smoothies?|lemonade|limeade|lattes?|punch|martinis?|sangria|iced tea|sweet tea|hot chocolate|hot cocoa|eggnog|milkshakes?|shake|spritz|negroni|daiquiri|highball|mimosas?|cold brew|horchata|kombucha|cider|agua fresca|toddy|fizz|mule|colada|paloma|spritzer|chai|slush(?:ie)?|bloody mary|whiskey sour|manhattan|drinks?|liqueur|lassi|matcha|coffee|tea|juice|frappe")
    private val sauce = re("sauce|dressing|vinaigrette|marinade|seasoning|rub|spice (?:mix|blend)|(?:pie|curry|five|pumpkin|mixed) spices?|glaze|frosting|icing|gravy|stock|broth|pesto|aioli|mayo|mayonnaise|chutney|relish|jam|jelly|preserves|marmalade|syrup|paste|salsa|ketchup|mustard|crust|dough|pastry|filling|powder|croutons|breadcrumbs|mirepoix|confit|hollandaise|bechamel|toum|tzatziki|chimichurri|harissa|sofrito|roux|curd|ganache|buttercream|topping|crema|ghee|brine|starter|levain|vinegar|oil|extract|salt|butter|pickles?|pickled .*|garam masala|sprinkles|base|mix|bisquick|cream cheese|queso fresco|ricotta|yogurt|whipped cream|pickled")
    private val dessert = re("cakes?|cheesecakes?|cupcakes?|cookies?|brownies?|blondies?|tarts?|puddings?|ice cream|gelato|sorbet|sherbet|fudge|cand(?:y|ies|ied)|truffles?|tiramisu|crumbles?|cobblers?|crisp|mousse|custard|meringues?|macarons?|macaroons?|donuts?|doughnuts?|churros?|pavlova|parfaits?|panna cotta|brittle|shortbread|marshmallows?|baklava|eclairs?|cream puffs?|flan|toffee|popsicles?|sundaes?|trifle|snickerdoodles?|gingersnaps?|gingerbread|bark|fool|souffle|clafoutis|bread pudding|sticky buns?|dessert|s'?mores|buckle|galette|biscotti|wafers|caramels?|pralines?|nougat|turnovers?|lemon bars?|bars?|semifreddo|madeleines?|financiers?|jello|choux|creme (?:patissiere|brulee|caramel)|pizzelles?|spritz cookies|fritters? apple|apple fritters?|ladyfingers|craquelin|ice cream cones?|toffee bits|chocolate")
    private val breakfast = re("pancakes?|waffles?|omelet(?:te)?s?|omurice|frittatas?|scrambled|french toast|granola|oatmeal|porridge|breakfast|brunch|muffins?|hash|eggs? benedict|quiches?|overnight oats|cr[eê]pes?|dutch baby|shakshuka|huevos|scones?|coffee cake|cinnamon rolls?|grits|congee|poached eggs?|fried eggs?|boiled eggs?|migas|chilaquiles|baked eggs|strata|chia pudding|muesli|bagels?")
    private val bread = re("breads?|baguettes?|focaccia|ciabatta|naan|tortillas|flour tortillas|corn tortillas|pitas?|brioche|cornbread|biscuits?|sourdough|flatbreads?|dinner rolls?|rolls|buns?|challah|pretzels?|lavash|roti|chapati|boule|loaf|english muffins?|breadsticks|popovers|yorkshire puddings?|bialys?|crackers?")
    private val snack = re("dips?|nachos|poppers|deviled eggs?|bruschetta|crostini|appetizers?|popcorn|trail mix|energy (?:balls?|bites?)|hummus|guacamole|spring rolls?|egg rolls?|summer rolls?|chips|snacks?|roasted chickpeas|crispy chickpeas|nuts|pigs in a blanket|cheese ball|queso|bites|arancini|croquettes?|samosas?|pinwheels|mozzarella sticks|onion rings|jerky|canap[eé]s|cheese board|baba ganoush|taquitos|wontons?|potstickers?|skewers? caprese|seasoned pretzels|party mix|chex mix|granola bars?|protein bars?")
    private val side = re("slaw|coleslaw|mashed|sides?|roasted (?:vegetables|broccoli|cauliflower|carrots|potatoes|brussels sprouts|asparagus|squash|sweet potatoes|beets|cabbage|garlic|mushrooms|zucchini|peppers|cherry tomatoes|green beans|eggplant)|potato(?:es)?|fries|green beans|brussels sprouts?|asparagus|pilaf|corn on the cob|creamed (?:corn|spinach)|collards?|collard greens|baked beans|refried beans|stuffing|coconut rice|cilantro lime rice|rice|latkes|hash browns|broccoli|cauliflower|carrots|spinach|kale|beets|zucchini|squash|cabbage|couscous|vegetables|applesauce|cranberry sauce|polenta|quinoa|black beans|beans|hush ?puppies|tater tots|greens|mushrooms|corn|artichokes?|okra|peas|onions|bok choy|cucumbers?|tomatoes")
    private val salad = re("salads?|tabbouleh|panzanella")
    private val dinner = re("soup|stew|chili|chowder|curry|casserole|lasagna|enchiladas?|tacos?|burritos?|quesadillas?|fajitas?|stir[- ]?fry|stir[- ]?fried|fried rice|risotto|paella|jambalaya|gumbo|pot roast|meatloaf|meatballs?|burgers?|sandwich(?:es)?|wraps?|pizza|pasta|spaghetti|linguine|fettuccine|penne|carbonara|bolognese|ramen|pho|noodles?|lo mein|pad thai|teriyaki|kebabs?|kabobs?|souvlaki|gyros?|schnitzel|parmesan chicken|chicken|beef|pork|turkey|lamb|salmon|shrimp|fish|tuna|cod|tilapia|steaks?|ribs|roast|brisket|goulash|stroganoff|sloppy joes?|pot pie|shepherd'?s pie|mac (?:and|n|&) cheese|macaroni and cheese|dumplings?|gnocchi|ravioli|tortellini|biryani|tikka masala|bibimbap|poke|sushi|bowls?|skillet|sheet pan|stuffed peppers|bratwurst|sausages?|tofu|tempeh|venison|elk|ham|wings|drumsticks|thighs|scallops|crab cakes|falafel|calzones?|stromboli|empanadas?|tamales?|pozole|birria|carnitas|barbacoa|adobo|ragu|hot dogs?|dal|daal|dahl|minestrone|bisque|cacciatore|piccata|marsala|scampi|kung pao|general tso'?s|sweet and sour|orange chicken|roulade|osso buco|coq au vin|bourguignon|cassoulet|moussaka|spanakopita|pierogi|ratatouille")

    /** Names that would fool the word lists. */
    private val known = listOf(
        re("french toast") to Meal.BREAKFAST, re("egg foo young|p[aâ]t[eé] chinois|corned beef and cabbage|pulled (?:rabbit|pork|chicken|beef|turkey)|meat ?loaf|shish tawook|carne asada|al pastor|hamburger patt(?:y|ies)|sausage rolls?|croque[ -]monsieur|borscht|okroshka|tortilla espanola") to Meal.DINNER,
        re("(?:roasted|baked|mashed|candied) sweet potato(?:es)?|sweet potato fries|refried beans") to Meal.SIDE, re("grilled cheese") to Meal.DINNER, re("compote") to Meal.SAUCE,
    )

    private val byTag = listOf(
        re("desserts?|sweets?|cakes?|cookies?|candy|pies?|baking sweet|frozen desserts?|puddings?") to Meal.DESSERT,
        re("drinks?|beverages?|cocktails?|smoothies?") to Meal.DRINK,
        re("breakfasts?|brunch") to Meal.BREAKFAST,
        re("sauces?|condiments?|dressings?|seasonings?|spice mix(?:es)?|spice blends?|basics?|staples?|marinades?|jams?|frostings?|dips?/sauces?|stocks?") to Meal.SAUCE,
        re("breads?") to Meal.BREAD,
        re("side|sides|side dish(?:es)?|salads?|vegetable sides?") to Meal.SIDE,
        re("appetizers?|starters?|snacks?|hors d'?oeuvres?|finger food|dips?") to Meal.SNACK,
        re("main|mains|main course|main dish(?:es)?|dinners?|entrees?|entr[eé]es?|lunch|suppers?|soups?|stews?|pasta|casseroles?|sandwich(?:es)?|curry|pizza") to Meal.DINNER,
    )

    fun guess(title: String, foods: Collection<Food>, tags: List<String> = emptyList()): Meal {
        val t = Names.fold(title).lowercase().replace('-', ' ').replace('_', ' ').replace(Regex("^\\d{4} \\d\\d \\d\\d "), "")
        val hearty = foods.any { it.main } || foods.any { it.category == Category.CANNED && ("bean" in it.key || it.key == "lentil" || it.key == "chickpea") } && foods.size >= 5
        val sweet = foods.any { it.key in setOf("sugar", "brown-sugar", "powdered-sugar", "honey", "maple-syrup", "chocolate", "chocolate-chip", "condensed-milk") }
        val savory = foods.any { it.key in setOf("onion", "garlic", "chicken-broth", "beef-broth", "vegetable-broth", "soy-sauce", "cumin", "black-bean") || it.main }

        known.firstOrNull { it.first.containsMatchIn(t) && !Regex("casserole|sauce|seasoning|marinade|rub|spice|adobo").containsMatchIn(t) }?.let { return it.second }
        val name = title(t, hearty, sweet, savory)
        val tag = tags.asSequence().map { Names.fold(it).lowercase() }.flatMap { g -> byTag.asSequence().filter { it.first.containsMatchIn(g) }.map { it.second } }.firstOrNull()
        if (tag != null) {
            // A tag like "side" on "Taco Seasoning" is wrong more often than the title is.
            if (tag == Meal.DINNER && name != null && name in setOf(Meal.SAUCE, Meal.DESSERT, Meal.DRINK) && !hearty) return name
            if (tag == Meal.SIDE && hearty && name == Meal.DINNER) return Meal.DINNER
            if (tag == Meal.SAUCE && name != null && name != Meal.SAUCE) return name
            return tag
        }
        if (name != null) return name

        val flour = foods.any { it.key == "flour" || it.parent == "flour" }
        return when {
            hearty -> Meal.DINNER
            flour && sweet && !savory -> Meal.DESSERT
            flour && !savory && foods.any { it.key == "yeast" || it.key == "baking-powder" } -> Meal.BREAD
            foods.any { it.parent == "pasta" || it.key == "pasta" || it.key == "noodle" || it.key == "rice-noodle" } -> Meal.DINNER
            foods.size <= 4 && foods.count { it.category == Category.PRODUCE } == 0 -> Meal.SAUCE
            sweet && !savory -> Meal.DESSERT
            foods.count { it.category == Category.PRODUCE } >= 1 && foods.size <= 9 -> Meal.SIDE
            foods.size >= 7 -> Meal.DINNER
            else -> Meal.SIDE
        }
    }

    private fun title(t: String, hearty: Boolean, sweet: Boolean, savory: Boolean): Meal? {
        // "Chicken in mushroom sauce": what the dish is comes before "with", "in" and "for".
        val head = t.split(Regex("\\s+(?:with|in|for|and served|topped|over|from|using)\\s+")).first().trim()
        fun last(r: Regex): Int = r.findAll(head).lastOrNull()?.range?.last ?: -1
        val end = head.length - 1
        if (Regex("\\bdough\\b").containsMatchIn(head) && !Regex("cookie|edible").containsMatchIn(head)) return Meal.SAUCE
        val pie = Regex("\\bpies?\\b").containsMatchIn(head)
        if (pie && !Regex("\\bcrust|dough|filling|spice\\b").containsMatchIn(head)) return if (notDessertPie.containsMatchIn(head) || hearty) Meal.DINNER else Meal.DESSERT
        // The word the name ends with says the most.
        val ends = listOf(sauce to Meal.SAUCE, drink to Meal.DRINK, breakfast to Meal.BREAKFAST, dessert to Meal.DESSERT, snack to Meal.SNACK, bread to Meal.BREAD, dinner to Meal.DINNER, salad to Meal.SIDE, side to Meal.SIDE)
        val hit = ends.filter { last(it.first) == end }.map { it.second }
        if (Meal.SAUCE in hit && !(hearty && Regex("\\b(?:butter|stock|base|mix|yogurt|salt|oil|vinegar|paste)$").containsMatchIn(head).not() && head.split(' ').size > 3 && dinner.containsMatchIn(head))) return Meal.SAUCE
        if (salad.containsMatchIn(head)) return if (hearty && Regex("chicken|steak|salmon|shrimp|tuna|taco|cobb|beef|turkey|pasta|chef").containsMatchIn(head)) Meal.DINNER else if (sweet && !savory && Regex("fruit|berry|jello|fluff").containsMatchIn(head)) Meal.DESSERT else Meal.SIDE
        for (m in hit) {
            if (m == Meal.DRINK && savory) continue
            if (m == Meal.DESSERT && savory && hearty) continue
            if (m == Meal.SIDE && hearty && dinner.containsMatchIn(head)) return Meal.DINNER
            if (m == Meal.BREAD && Regex("cabbage rolls?|egg rolls?|spring rolls?|sushi rolls?|lobster rolls?").containsMatchIn(head)) return if (Regex("egg|spring").containsMatchIn(head)) Meal.SNACK else Meal.DINNER
            return m
        }
        // Otherwise any word of the title.
        return when {
            dinner.containsMatchIn(head) && savory -> Meal.DINNER
            breakfast.containsMatchIn(head) -> Meal.BREAKFAST
            dessert.containsMatchIn(head) && !savory -> Meal.DESSERT
            bread.containsMatchIn(head) && !hearty -> Meal.BREAD
            snack.containsMatchIn(head) -> Meal.SNACK
            dinner.containsMatchIn(head) -> Meal.DINNER
            side.containsMatchIn(head) -> if (hearty) Meal.DINNER else Meal.SIDE
            sauce.containsMatchIn(head) && !hearty -> Meal.SAUCE
            else -> null
        }
    }
}

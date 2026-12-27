// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cooklang files, web pages, TheMealDB, typed recipes, and what a recipe is for. */
class RecipeTest {
    private val book = Core.foods

    private val tacos = """
        ---
        title: Weeknight Tacos
        servings: 4
        time: 25 minutes
        tags: [dinner, quick]
        source: https://example.org/tacos
        ---

        Brown @ground beef{1%lb}(80/20) in a #large skillet{} for ~{8%minutes}. -- don't drain

        Stir in @taco seasoning{1%packet} and @water{1/2%cup}. Add @salt.

        = To serve

        Warm @corn tortillas{8}, top with @cheddar{1%cup}(shredded) and @cilantro{}(optional). More @salt{1/4%tsp}.
    """.trimIndent()

    @Test fun cooklang() {
        val r = Cook.parse(tacos)
        assertEquals("Weeknight Tacos", r.title)
        assertEquals(4.0, r.servings!!, 0.0)
        assertEquals(25, r.minutes)
        assertEquals("https://example.org/tacos", r.url)
        assertEquals(listOf("dinner", "quick"), r.tags)
        assertEquals(listOf("ground beef", "taco seasoning", "water", "salt", "corn tortillas", "cheddar", "cilantro"), r.ings.map { it.name })
        assertEquals(Amt(1.0, U.LB), r.ings[0].amt)
        assertEquals(Amt(0.25, U.TSP), r.ings[3].amt)
        assertTrue(r.ings[6].optional)
        assertEquals(3, r.steps.size)
        assertEquals("Brown ground beef in a large skillet for 8 minutes.", r.steps[0].text)
        assertEquals(480, r.steps[0].spans.first { it.seconds > 0 }.seconds)
        assertEquals("To serve", r.steps[2].part)
    }

    @Test fun olderFiles() {
        val r = Cook.parse(">> servings: 2\n>> source: https://example.org/x\nBoil @pasta{8%oz}.\nAdd @kosher salt and @freshly ground black pepper to taste.\nToss with @butter{2%tbsp} and more @butter{1%tbsp}.", "Buttered pasta")
        assertEquals("Buttered pasta", r.title)
        assertEquals(3, r.steps.size)
        assertEquals(listOf("pasta", "kosher salt", "freshly ground black pepper", "butter"), r.ings.map { it.name })
        assertEquals(3.0, r.ings[3].amt!!.n, 1e-9)
    }

    @Test fun thingsMadeInEarlierStepsArentIngredients() {
        val r = Cook.parse("Crisp @bacon{4%slices}(thick) ~fry{2%min}.\n\nStack @&(~1)crisped bacon{} on @toast{2} with @&bacon{1%slice}.")
        assertEquals(listOf("bacon", "toast"), r.ings.map { it.name })
        assertEquals(5.0, r.ings[0].amt!!.n, 0.0)
        assertEquals("Stack crisped bacon on toast with bacon.", r.steps[1].text)
        assertEquals("Crisp bacon 2 min.", r.steps[0].text)
    }

    @Test fun factsAreAddedToAFile() {
        val a = Cook.withMeta("---\ntitle: Old\ntags: [x, y]\n---\n\nMix @flour{1%cup}.", mapOf("title" to "New: Better", "image" to "https://x.org/a.jpg"))
        val r = Cook.parse(a)
        assertEquals("New: Better", r.title)
        assertEquals("https://x.org/a.jpg", r.image)
        assertEquals(listOf("x", "y"), r.tags)
        assertEquals("flour", r.ings[0].name)
        val b = Cook.parse(Cook.withMeta(">> title: Old\n>> servings: 3\nMix @flour{1%cup}.", mapOf("title" to "New", "meal" to "dinner")))
        assertEquals("New", b.title)
        assertEquals(3.0, b.servings!!, 0.0)
        assertEquals(Meal.DINNER, b.meal)
        assertEquals("Soup", Cook.parse(Cook.withMeta("Boil @water{}.", mapOf("title" to "Soup"))).title)
    }

    @Test fun theListIsntAStep() {
        val r = Cook.parse(Draft("Eggs", listOf("2 eggs", "1 tbsp butter, soft"), listOf("Melt the butter.", "Fry the eggs.")).cook())
        assertEquals(3, r.steps.size)
        assertEquals(listOf("Melt the butter.", "Fry the eggs."), r.method.map { it.text })
    }

    @Test fun fractionsWrittenAsOneCharacter() {
        val r = Cook.parse("Place @all-purpose flour{½%cup} with @lemon{½} and @milk{1½%cups} for ~{½%hour}.")
        assertEquals(listOf(Amt(0.5, U.CUP), Amt(0.5, U.EACH), Amt(1.5, U.CUP)), r.ings.map { it.amt })
        assertEquals(1800, r.steps[0].spans.first { it.seconds > 0 }.seconds)
    }

    @Test fun nothingBreaksIt() {
        for (s in listOf("", "---", "@", "@{", "@a{", "~{", "#", "a@b.com", "@x{1%}", "@x{%cup}", "= \n=", "[- open", "---\nx\n---", "@half and half{1%cup}", "@salt{=1%tsp}", "\\@home")) Cook.parse(s)
        assertEquals("half and half", Cook.parse("@half and half{1%cup}").ings[0].name)
        assertEquals("Mail a@b.com now", Cook.parse("Mail a\\@b.com now").steps[0].text)
    }

    @Test fun writtenFilesReadBack() {
        val d = Draft(
            "Chicken \"Souvlaki\": the good one", listOf("For the marinade:", "2 tablespoons olive oil", "Juice of 1 lemon", "2 (15 oz) cans chickpeas, drained", "1 ½ lbs boneless, skinless chicken thighs, cut into chunks", "Salt and pepper", "1 cup half and half", "2 tbsp parsley (optional)"),
            listOf("Mix it. Email me @home #1.", "Grill 10 minutes."), 4.0, 35, "https://example.org/s", "https://example.org/s.jpg", "A. Cook", listOf("Greek"), mapOf("nutrition-calories" to "320 kcal"),
        )
        val text = d.cook(Meal.DINNER)
        val r = Cook.parse(text)
        assertEquals("Chicken \"Souvlaki\": the good one", r.title)
        assertEquals(4.0, r.servings!!, 0.0)
        assertEquals(35, r.minutes)
        assertEquals(Meal.DINNER, r.meal)
        assertEquals("320 kcal", r.meta["nutrition-calories"])
        val foods = r.ings.map { book.match(it.name)?.key }
        assertEquals(listOf("olive-oil", "lemon", "chickpea", "chicken-thigh", "salt", "pepper", "half-and-half", "parsley"), foods)
        assertEquals(Amt(2.0, U.CAN), r.ings[2].amt)
        assertEquals(15.0, r.ings[2].each!!.n, 0.0)
        assertEquals(Amt(1.5, U.LB), r.ings[3].amt)
        assertTrue(r.ings[7].optional)
        assertEquals("Mix it. Email me @home #1.", r.steps[1].text)
        assertEquals("Marinade", r.ings[0].part)
    }

    @Test fun webPage() {
        val html = """<html><head><script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"WebPage","name":"x"},
            {"@type":["Recipe","NewsArticle"],"name":"Skillet Beans &amp; Rice","image":{"@type":"ImageObject","url":"https://example.org/b.jpg"},"author":[{"@type":"Person","name":"Sam"}],
            "recipeYield":["4","4 servings"],"prepTime":"PT10M","cookTime":"PT20M","recipeIngredient":["1 cup rice","1 can (15 oz.) black beans","&frac12; tsp cumin"],
            "recipeInstructions":[{"@type":"HowToSection","name":"Beans","itemListElement":[{"@type":"HowToStep","text":"<p>Warm the beans.</p>"},{"@type":"HowToStep","text":"2. Add rice."}]}],
            "nutrition":{"@type":"NutritionInformation","calories":"310 kcal"}}]}</script></head></html>"""
        val d = WebRecipe.fromJsonLd(WebRecipe.blocks(html), "https://example.org/beans")!!
        assertEquals("Skillet Beans & Rice", d.title)
        assertEquals(4.0, d.servings!!, 0.0)
        assertEquals(30, d.minutes)
        assertEquals("https://example.org/b.jpg", d.image)
        assertEquals(listOf("Beans: Warm the beans.", "Add rice."), d.steps)
        assertEquals(0.5, Lines.parse(d.ingredients[2]).first().amt!!.n, 1e-9)
        assertEquals("310 kcal", d.extra["nutrition-calories"])
        assertNull(WebRecipe.fromJsonLd(listOf("{\"@type\":\"Article\"}", "not json", "{\"@type\":\"Recipe\",\"name\":\"empty\"}")))
    }

    @Test fun mealDb() {
        val m = Json.map("""{"idMeal":"1","strMeal":"Teriyaki Chicken","strCategory":"Chicken","strArea":"Japanese","strInstructions":"STEP 1\r\nPreheat oven.\r\n\r\n2. Bake it.","strIngredient1":"soy sauce","strMeasure1":"3/4 cup","strIngredient2":"Salt","strMeasure2":"to taste","strIngredient3":"","strMeasure3":" ","strIngredient4":"Eggs","strMeasure4":"2"}""")
        val d = MealDb.draft(m)!!
        assertEquals(listOf("3/4 cup soy sauce", "Salt, to taste", "2 Eggs"), d.ingredients)
        assertEquals(listOf("Preheat oven.", "Bake it."), d.steps)
        assertEquals(Meal.DINNER, MealDb.meal(m))
    }

    @Test fun typed() {
        val d = TextRecipe.parse("GRANDMA'S CHILI\nServes 6\nIngredients\n1 lb ground beef\n2 cans kidney beans\n1 onion, chopped\nDirections\n1. Brown the beef with\nthe onion.\n2. Add beans. Simmer 1 hour.")
        assertEquals("Grandma's chili", d.title)
        assertEquals(6.0, d.servings!!, 0.0)
        assertEquals(3, d.ingredients.size)
        assertEquals(listOf("Brown the beef with the onion.", "Add beans. Simmer 1 hour."), d.steps)
        val bare = TextRecipe.parse("Toast\n2 slices bread\n1 tbsp butter\nToast the bread and spread the butter on it while it is hot.")
        assertEquals(2, bare.ingredients.size)
        assertEquals(1, bare.steps.size)
    }

    @Test fun whatItsFor() {
        fun m(title: String, vararg ings: String, tags: List<String> = emptyList()) = Meals.guess(title, ings.mapNotNull { book.match(it) }, tags)
        assertEquals(Meal.SAUCE, m("Taco Seasoning", "chili powder", "cumin", "paprika"))
        assertEquals(Meal.DESSERT, m("Lemon Bars", "flour", "sugar", "butter", "lemon"))
        assertEquals(Meal.DINNER, m("Chicken Pot Pie", "chicken", "flour", "butter", "carrot"))
        assertEquals(Meal.DESSERT, m("Apple Pie", "apple", "sugar", "flour"))
        assertEquals(Meal.BREAKFAST, m("Fluffy Pancakes", "flour", "egg", "milk"))
        assertEquals(Meal.SIDE, m("Roasted Broccoli", "broccoli", "olive oil"))
        assertEquals(Meal.DINNER, m("Beef Stew with Red Wine Sauce", "beef chuck", "carrot", "onion"))
        assertEquals(Meal.BREAD, m("No-Knead Bread", "flour", "yeast", "salt"))
        assertEquals(Meal.DRINK, m("Classic Margarita", "tequila", "lime"))
        assertEquals(Meal.SNACK, m("Party Mix", "cereal", "pretzels", tags = listOf("Appetizer")))
    }

    @Test fun times() {
        assertEquals(90, Cook.minutes("PT1H30M"))
        assertEquals(90, Cook.minutes("1 hour 30 minutes"))
        assertEquals(45, Cook.minutes("45 min"))
        assertEquals(20, Cook.minutes("20"))
        assertNull(Cook.minutes("a while"))
    }

    @Test fun namesForFiles() {
        assertEquals("Creme Brulee", Backup.fileName("Crème Brûlée!"))
        assertEquals("Recipe", Backup.fileName("???"))
        assertFalse(Backup.fileName("../../etc/passwd").contains('/'))
        assertNotNull(Cook.parse("x").title)
    }
}

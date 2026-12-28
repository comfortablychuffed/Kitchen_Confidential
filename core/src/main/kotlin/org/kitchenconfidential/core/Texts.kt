// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** What to paste into an AI app, so that what it gives back opens here (resources/kc/prompt-*.txt). */
object Prompts {
    const val BLANK = "[LINK OR RECIPE]"

    val food: String by lazy { Core.text("prompt-food.txt").trim() }
    private val recipeText: String by lazy { Core.text("prompt-recipe.txt").trim() }

    /** With the link or the recipe already in its place, when there is one. */
    fun recipe(about: String = ""): String = if (about.isBlank()) recipeText else recipeText.replace(BLANK, about.trim())
}

/**
 * The guide in the app (resources/kc/guide.md), in the little bit of Markdown it uses: "## " starts
 * a part, "- " a point, "1. " a step, and **this** is bold.
 */
object Guide {
    enum class Kind { TEXT, POINT, STEP }

    /** `bold` marks the pieces of the text that are. */
    class Block(val kind: Kind, val number: Int, val text: List<Pair<String, Boolean>>)
    class Part(val title: String, val blocks: List<Block>)

    val parts: List<Part> by lazy { read(Core.text("guide.md")) }

    fun read(text: String): List<Part> {
        val out = ArrayList<Part>()
        var title: String? = null
        var blocks = ArrayList<Block>()
        fun done() { title?.let { out.add(Part(it, blocks)) }; blocks = ArrayList() }
        for (raw in text.replace(Regex("(?s)<!--.*?-->"), "").lines()) {
            val l = raw.trim()
            val step = Regex("^(\\d+)\\. ").find(l)
            when {
                l.isEmpty() || l.startsWith("# ") -> {}
                l.startsWith("## ") -> { done(); title = l.removePrefix("## ") }
                title == null -> {}
                l.startsWith("- ") -> blocks.add(Block(Kind.POINT, 0, bold(l.drop(2))))
                step != null -> blocks.add(Block(Kind.STEP, step.groupValues[1].toInt(), bold(l.substring(step.value.length))))
                else -> blocks.add(Block(Kind.TEXT, 0, bold(l)))
            }
        }
        done()
        return out
    }

    private fun bold(s: String): List<Pair<String, Boolean>> = s.split("**").mapIndexed { i, x -> x to (i % 2 == 1) }.filter { it.first.isNotEmpty() }
}

// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import org.kitchenconfidential.core.*

/**
 * What an open page says about its recipe: the data most recipe pages carry for search engines
 * (JSON-LD), or else text the page itself marks as ingredients and steps.
 */
object PageReader {
    class Page(val recipe: Draft?, val selected: String)

    const val SCRIPT = """(function(){
var ld=[].map.call(document.querySelectorAll('script[type="application/ld+json"]'),function(s){return s.textContent});
var t=function(q){return [].map.call(document.querySelectorAll(q),function(e){return (e.innerText||e.textContent||e.content||'').trim()}).filter(function(x){return x})};
var one=function(q){var l=t(q);return l.length?l[0]:''};
return JSON.stringify({ld:ld,url:location.href,title:one('[itemtype*="schema.org/Recipe"] [itemprop="name"]')||one('h1')||document.title,image:(document.querySelector('meta[property="og:image"]')||{}).content||'',
ings:t('[itemprop="recipeIngredient"],[itemprop="ingredients"],.wprm-recipe-ingredient,.tasty-recipes-ingredients li,.mv-create-ingredients li'),
steps:t('[itemprop="recipeInstructions"] li,.wprm-recipe-instruction-text,.tasty-recipes-instructions li,.mv-create-instructions li'),
sel:String(window.getSelection()||'')})})()"""

    /** Reads the script's answer, which comes back as a string inside a string. */
    fun read(answer: String?, at: String): Page {
        try {
            val m = Json.map(Json.parse(answer ?: "") as? String ?: "{}")
            val url = m.str("url")?.takeIf { it.startsWith("http") } ?: at
            var d = WebRecipe.fromJsonLd(m.strs("ld"), url)
            if (d == null && m.strs("ings").size >= 2) d = Draft(Html.text(m.str("title") ?: "Recipe"), m.strs("ings").flatMap { it.lines() }.map { it.trim() }.filter { it.isNotEmpty() }, m.strs("steps"), url = url)
            if (d != null && d.image == null) d = d.copy(image = m.str("image")?.takeIf { it.startsWith("http") })
            return Page(d?.takeIf { it.good }, m.str("sel") ?: "")
        } catch (e: Exception) {
            Logs.add("page", "Couldn't read $at: $e")
            return Page(null, "")
        }
    }
}

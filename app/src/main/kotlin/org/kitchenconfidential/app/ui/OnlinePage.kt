// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.app.Net
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** Sites that open in the app, with the search filled in. They're browsed, not copied: a recipe is saved when "Save" is tapped. */
private val sites = listOf(
    "Budget Bytes" to "https://www.budgetbytes.com/?s=", "RecipeTin Eats" to "https://www.recipetineats.com/?s=", "Skinnytaste" to "https://www.skinnytaste.com/?s=",
)

/** Recipes on the web: the Cooklang index, searched by what's in the kitchen, and the recipe sites. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlinePage(words: String, start: List<String>, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val k by store.kitchen.collectAsStateWithLifecycle()
    var q by remember { mutableStateOf(words) }
    val with = remember { mutableStateListOf<String>().also { it.addAll(start) } }
    val found = remember { mutableStateListOf<Recipes.Found>() }
    var total by remember { mutableIntStateOf(-1) }
    var page by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf<String?>(null) }
    val matcher = remember(k) { store.matcher(k) }
    // Good things to search with: what runs out first, then the meat and fish.
    val offer = remember(k.packs) {
        val soon = store.actions().soon(k, 7).filter { !it.meal }.mapNotNull { store.book[it.food] }
        val main = k.packs.mapNotNull { store.book[it.food] }.filter { it.main }
        (soon + main).distinctBy { it.key }.filter { !it.vague && !it.always }.take(14)
    }

    fun search(next: Boolean) {
        if (busy) return
        busy = true
        wrong = null
        if (!next) { found.clear(); page = 0; total = -1 }
        scope.launch {
            try {
                val names = with.mapNotNull { store.book[it]?.name?.lowercase() }
                val (ids, n) = store.recipes.search(q.trim(), names, page + 1)
                val few = Semaphore(6)
                val got = coroutineScope { ids.map { id -> async { few.withPermit { store.recipes.found(id) } } }.map { it.await() } }.filterNotNull()
                val had = found.map { it.id }.toSet()
                found.addAll(got.filter { it.id !in had && it.card.needs.isNotEmpty() && !matcher.avoided(it.card) }.sortedBy { matcher.stand(it.card).let { s -> s.blocked * 10 + s.swaps } })
                page++
                total = n
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Logs.error("searching online", e)
                wrong = Net.why(e)
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { if (q.isNotBlank() || with.isNotEmpty()) search(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Head("Look online", onBack)
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Find(q, "A dish, or leave empty", onDone = { search(false) }) { q = it }
                    if (offer.isNotEmpty()) {
                        Text("With these from your kitchen", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (f in offer) FilterChip(f.key in with, { if (f.key in with) with.remove(f.key) else with.add(f.key) }, { Text(f.name) }) }
                    }
                    Wide("Search the Cooklang index", Modifier.padding(top = 8.dp), Ic.Search, enabled = !busy && (q.isNotBlank() || with.isNotEmpty())) { search(false) }
                    Section("Or browse a recipe site")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val ask = (listOf(q.trim()) + with.mapNotNull { store.book[it]?.name?.lowercase() }).filter { it.isNotEmpty() }.joinToString(" ")
                        for ((name, url) in sites) Quiet(name) { nav.go(Page.Web(if (ask.isEmpty()) url.substringBefore("?") else url + Uri.encode(ask))) }
                    }
                    if (total >= 0 || busy || wrong != null) Section(if (total > 0) "Found $total" else "Results")
                    if (wrong != null) Note(wrong!!)
                    if (total == 0 || (total > 0 && found.isEmpty() && !busy)) Note("Nothing found. Fewer words or fewer ingredients may help.")
                }
            }
            items(found, key = { it.id }) { f -> RecipeRow(matcher.stand(f.card), k, store, store.today()) { nav.go(Page.Fetched(f)) } }
            if (busy) item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() } }
            else if (total > page * 24) item { Quiet("Show more", Modifier.padding(16.dp).fillMaxWidth()) { search(true) } }
            item { Spacer(Modifier.navigationBarsPadding().height(16.dp)) }
        }
    }
}

// What the page says about its recipe: the data it carries for search engines, or marked-up text.
private const val READ = """(function(){
var ld=[].map.call(document.querySelectorAll('script[type="application/ld+json"]'),function(s){return s.textContent});
var t=function(q){return [].map.call(document.querySelectorAll(q),function(e){return (e.innerText||e.content||'').trim()}).filter(function(x){return x})};
var one=function(q){var l=t(q);return l.length?l[0]:''};
return JSON.stringify({ld:ld,url:location.href,title:one('[itemprop="name"]')||one('h1')||document.title,image:(document.querySelector('meta[property="og:image"]')||{}).content||'',
ings:t('[itemprop="recipeIngredient"],[itemprop="ingredients"],.wprm-recipe-ingredient,.tasty-recipes-ingredients li,.mv-create-ingredients li'),
steps:t('[itemprop="recipeInstructions"] li,.wprm-recipe-instruction-text,.tasty-recipes-instructions li,.mv-create-instructions li').concat([]),
sel:String(window.getSelection()||'')})})()"""

/** A recipe site inside the app. When the page has a recipe in it, "Save" keeps it. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPage(url: String, shared: Boolean, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var at by rememberSaveable { mutableStateOf(url) }
    var loading by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var can by remember { mutableStateOf(false) }

    fun read(w: WebView, then: (Draft?, String) -> Unit) = w.evaluateJavascript(READ) { answer ->
        try {
            // It comes back as a string inside a string.
            val m = Json.map(Json.parse(answer) as? String ?: "{}")
            val page = m.str("url") ?: at
            var d = WebRecipe.fromJsonLd(m.strs("ld"), page)
            if (d == null && m.strs("ings").size >= 2) d = Draft(Html.text(m.str("title") ?: "Recipe"), m.strs("ings").flatMap { it.lines() }.map { it.trim() }.filter { it.isNotEmpty() }, m.strs("steps"), url = page)
            if (d != null && d.image == null) d = d.copy(image = m.str("image")?.takeIf { it.startsWith("http") })
            then(d?.takeIf { it.good }, m.str("sel") ?: "")
        } catch (e: Exception) {
            Logs.add("page", "Couldn't read $at: $e")
            then(null, "")
        }
    }

    fun save(d: Draft) {
        val page = d.url ?: at
        val host = Uri.parse(page).host.orEmpty().removePrefix("www.")
        store.scope.launch {
            val c = store.recipes.save("web:" + page.substringAfter("://").substringBefore('?').substringBefore('#').trimEnd('/'), "web:$host", d.cook())
            if (shared) nav.swap(Page.OneRecipe(c.id)) else nav.go(Page.OneRecipe(c.id))
            store.say("Saved: ${c.title}")
        }
    }

    // Pages fill themselves in after they've loaded, so look a few times.
    LaunchedEffect(at, loading) {
        draft = null
        for (wait in listOf(300L, 900L, 1800L, 3000L)) {
            delay(wait)
            web?.let { w -> read(w) { d, _ -> if (d != null) draft = d } }
            if (draft != null) break
        }
    }
    BackHandler(can) { web?.goBack() }

    Column(Modifier.fillMaxSize().imePadding()) {
        Head(Uri.parse(at).host.orEmpty().removePrefix("www."), onBack) {
            val app = androidx.compose.ui.platform.LocalContext.current
            Act(Ic.Refresh, "Load again") { web?.reload() }
            Act(Ic.Out, "Open in the browser") { Files.openPage(app, at) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
        AndroidView({ c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webViewClient = object : WebViewClient() {
                    // Only web pages: no links into other apps.
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.scheme != "https" && r.url.scheme != "http"
                    override fun onPageStarted(v: WebView, u: String, i: Bitmap?) { loading = true; at = u }
                    override fun onPageFinished(v: WebView, u: String) { loading = false; at = u; can = v.canGoBack() }
                    override fun doUpdateVisitedHistory(v: WebView, u: String, again: Boolean) { at = u; can = v.canGoBack() }
                    override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) Logs.add("page", "${r.url}: ${e.description}") }
                }
                web = this
                loadUrl(at)
            }
        }, Modifier.weight(1f).fillMaxWidth(), onRelease = { w ->
            w.stopLoading()
            w.destroy()
            // Nothing of the visit is kept.
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        })
        Bottom {
            val d = draft
            if (d != null) Column {
                Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text("${d.ingredients.size} ingredients, ${d.steps.size} steps", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Wide("Save this recipe", icon = Ic.Save) { save(d) }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (loading) "Loading…" else "No recipe found on this page. Open one, or select its text and tap", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({
                    web?.let { w -> read(w) { got, sel ->
                        if (got != null) draft = got
                        else if (sel.length > 40) nav.go(Page.Write(text = sel))
                        else { Logs.add("page", "No recipe data: $at"); store.say("There's no recipe data on this page. Select the recipe's text first, then tap again.") }
                    } }
                }, enabled = !loading) { Text("Use the text") }
            }
        }
    }
}

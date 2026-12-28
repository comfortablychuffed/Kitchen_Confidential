// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

enum class Tab(val label: String) { KITCHEN("Kitchen"), RECIPES("Recipes"), GROCERIES("Groceries"), MORE("More") }

/** A screen on top of the tabs. */
sealed class Page {
    /** Tells two visits to the same page apart, so each keeps its own place. */
    val key: String = "${this::class.java.simpleName}-${System.nanoTime()}"

    class Scan : Page()
    class AddItem(val name: String = "", val food: Food? = null) : Page()
    class EditItem(val id: String) : Page()
    class Staples : Page()
    class SetupHelp : Page()
    class SetupFile(val rows: List<SetupRow>, val receipt: Receipt? = null, val lines: List<String> = emptyList()) : Page()
    class FromReceipt(val files: List<Uri> = emptyList(), val text: String = "") : Page()
    /** Something was shared that could be a receipt or a recipe. */
    class WhatIsIt(val files: List<Uri>) : Page()
    class Places : Page()
    class OneSpot(val id: String) : Page()
    class Review : Page()
    class Photo(val file: String) : Page()
    class OneRecipe(val id: String) : Page()
    class Fetched(val found: Recipes.Found) : Page()
    class Write(val id: String? = null, val text: String = "", val picture: Uri? = null) : Page()
    class Stove(val id: String) : Page()
    class Imported(val ids: List<String>) : Page()
    /** Labels to print for these packages. */
    class Labels(val ids: List<String>) : Page()
    /** A finished meal that isn't from a recipe here. */
    class Leftovers : Page()
    /** A label from another kitchen, or for something that's gone. */
    class FoundLabel(val label: Label) : Page()
    class Converter : Page()
    class AiPrompts(val recipe: Boolean = false) : Page()
    class HowTo : Page()
    class Online(val words: String = "", val with: List<String> = emptyList()) : Page()
    class Web(val url: String, val shared: Boolean = false) : Page()
    class SwapList : Page()
    class AvoidList : Page()
    class Always : Page()
    class KeepList : Page()
    class AlertSettings : Page()
    class BackupSettings : Page()
    class Sources : Page()
    class Log : Page()
    class About : Page()
}

/** What was decided about a recipe before cooking it: how much to make, and what stands in for what. */
@Stable
class Plan {
    var times by mutableDoubleStateOf(1.0)
    /** By the ingredient's number in the recipe. */
    val choices = mutableStateMapOf<Int, Choice>()
    /** It was looked up whether this recipe is on the stove (see planOf). */
    var ready = false
}

/** Where the person is: a tab, and the pages opened on top of it. */
@Stable
class Nav {
    var tab by mutableStateOf(Tab.KITCHEN)
    val pages = mutableStateListOf<Page>()
    /** The kitchen tab shows only what to use soon. */
    var soon by mutableStateOf(false)
    /** The recipes tab shows what uses this food. */
    var use by mutableStateOf<String?>(null)
    /** The food whose sheet is open on the kitchen tab, and which package of it. */
    var item by mutableStateOf<String?>(null)
    var pack by mutableStateOf<String?>(null)
    private val plans = LinkedHashMap<String, Plan>()

    /** The same for the recipe's page, the cooking page and "Made it". */
    fun plan(recipe: String): Plan = plans.getOrPut(recipe) { if (plans.size > 30) plans.remove(plans.keys.first()); Plan() }

    fun go(p: Page) { pages.add(p) }
    fun back() { if (pages.isNotEmpty()) pages.removeAt(pages.size - 1) }
    fun swap(p: Page) { back(); go(p) }
    fun home(t: Tab) { pages.clear(); tab = t; item = null; pack = null }
    fun recipesWith(food: String) { use = food; home(Tab.RECIPES) }

    /** Opens a package on the kitchen tab. */
    fun show(p: Pack) { home(Tab.KITCHEN); soon = false; pack = p.id; item = p.food }

    /** A leftovers label was scanned: its container, or what the label says when it isn't here. */
    fun label(store: Store, l: Label) {
        val p = store.kitchen.value.packs.firstOrNull { it.id == l.id }
        if (p != null) show(p) else { home(Tab.KITCHEN); go(Page.FoundLabel(l)) }
    }

    /** Text shared or scanned: a label, a link to a recipe page, an order, a list of foods, or a recipe. */
    fun incoming(store: Store, text: String) {
        val found = Label.read(text)
        val url = Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')')
        when {
            found != null -> label(store, found)
            Setup.looks(text) -> csv(store, text)
            Cook.looks(text) -> store.scope.launch { recipes(store, Cook.files(text), "Recipe") }
            Receipts.looks(text) -> { home(Tab.KITCHEN); go(Page.FromReceipt(text = text)) }
            url != null && text.length < url.length + 400 -> { tab = Tab.RECIPES; go(Page.Web(url.replaceFirst("http://", "https://"), shared = true)) }
            else -> { tab = Tab.RECIPES; go(Page.Write(text = text)) }
        }
    }

    private fun csv(store: Store, text: String) {
        val rows = Setup.parse(Setup.only(text), store.book, store.today())
        if (rows.isEmpty()) store.say("There's nothing in that file to add") else { home(Tab.KITCHEN); go(Page.SetupFile(Setup.compare(store.kitchen.value, rows))) }
    }

    private suspend fun recipes(store: Store, files: List<String>, name: String) {
        val c = store.recipes.import(files, name)
        home(Tab.RECIPES)
        if (c.size == 1) { go(Page.OneRecipe(c[0].id)); store.say("Saved: ${c[0].title}") } else if (c.isNotEmpty()) go(Page.Imported(c.map { it.id }))
    }

    /** Files shared to the app or opened from it: recipes, a food list, a receipt, or a backup. */
    suspend fun incoming(store: Store, from: List<Uri>) {
        if (from.isEmpty()) return
        val read = from.mapNotNull { u -> Files.read(store.app, u)?.let { u to it } }
        if (read.isEmpty()) return store.say("That file couldn't be opened")
        val pictures = read.filter { it.second.picture }.map { it.first }
        if (pictures.isNotEmpty()) { home(Tab.KITCHEN); return go(Page.WhatIsIt(pictures)) }
        // Several recipe files at once are all saved.
        val cook = read.map { it.second }.filter { !it.zip && !it.pdf && !it.page && Cook.looks(it.text) }
        if (cook.isNotEmpty()) {
            if (cook.size < read.size) store.say("${read.size - cook.size} of the files ${if (read.size - cook.size == 1) "isn't a recipe" else "aren't recipes"}")
            return recipes(store, cook.flatMap { Cook.files(it.text) }, cook[0].name.substringBeforeLast('.'))
        }
        val (uri, f) = read[0]
        when {
            f.zip -> { home(Tab.MORE); go(Page.BackupSettings()); pending = uri }
            f.pdf || f.page -> { home(Tab.KITCHEN); go(Page.FromReceipt(files = listOf(uri))) }
            f.name.endsWith(".csv", true) || f.name.endsWith(".tsv", true) || Setup.looks(f.text) -> csv(store, f.text)
            Receipts.looks(f.text) -> { home(Tab.KITCHEN); go(Page.FromReceipt(text = f.text)) }
            else -> { home(Tab.RECIPES); go(Page.Write(text = f.text)) }
        }
    }

    /** A backup waiting for a yes. */
    var pending by mutableStateOf<Uri?>(null)
}

val LocalNav = staticCompositionLocalOf<Nav> { error("no nav") }

/** A message is showing at the bottom of the screen. */
private val LocalTalking = compositionLocalOf { false }

/** For the round buttons: up a little while a message is showing. */
@Composable
fun Modifier.lift(): Modifier {
    val y by animateDpAsState(if (LocalTalking.current) 58.dp else 0.dp, label = "lift")
    return this.offset(y = -y)
}

@Composable
fun Root(store: Store, nav: Nav) {
    KitchenTheme {
        CompositionLocalProvider(LocalStore provides store, LocalNav provides nav) {
            val snack = remember { SnackbarHostState() }
            LaunchedEffect(Unit) {
                store.messages.collect { m ->
                    snack.currentSnackbarData?.dismiss()
                    launch {
                        val r = snack.showSnackbar(m.text, if (m.undo != null) "Undo" else null, duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
                        if (r == SnackbarResult.ActionPerformed) store.undo(m)
                    }
                }
            }
            // Everything counted in days starts over when the app is opened on another day.
            var day by remember { mutableIntStateOf(store.today()) }
            LifecycleResumeEffect(Unit) { day = store.today(); onPauseOrDispose {} }
            key(day) { Screens(store, nav, snack) }
            AfterUpdate(store)
        }
    }
}

@Composable
private fun Screens(store: Store, nav: Nav, snack: SnackbarHostState) {
    val top = nav.pages.lastOrNull()
    BackHandler(top != null || nav.tab != Tab.KITCHEN) { if (top != null) nav.back() else nav.tab = Tab.KITCHEN }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snack, if (top != null) Modifier.navigationBarsPadding().padding(bottom = 64.dp) else Modifier) },
        bottomBar = { if (top == null) Column { OnTheStove(store, nav); Tabs(store, nav) } },
    ) { pad ->
        val holder = rememberSaveableStateHolder()
        CompositionLocalProvider(LocalTalking provides (snack.currentSnackbarData != null)) {
            Box(Modifier.fillMaxSize().padding(pad).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                if (top == null) holder.SaveableStateProvider(nav.tab.name) {
                    when (nav.tab) {
                        Tab.KITCHEN -> KitchenTab()
                        Tab.RECIPES -> RecipesTab()
                        Tab.GROCERIES -> GroceriesTab()
                        Tab.MORE -> MoreTab()
                    }
                } else holder.SaveableStateProvider(top.key) { PageView(top, nav) }
            }
        }
    }
}

@Composable
private fun PageView(p: Page, nav: Nav) {
    val back = nav::back
    when (p) {
        is Page.Scan -> ScanPage(back)
        is Page.AddItem -> AddPage(p.name, p.food, back)
        is Page.EditItem -> EditPage(p.id, back)
        is Page.Staples -> StaplesPage(back)
        is Page.SetupHelp -> SetupHelpPage(back)
        is Page.SetupFile -> SetupFilePage(p.rows, p.receipt, p.lines, back)
        is Page.FromReceipt -> ReceiptPage(p.files, p.text, back)
        is Page.WhatIsIt -> WhatIsItPage(p.files, back)
        is Page.Places -> PlacesPage(back)
        is Page.OneSpot -> SpotPage(p.id, back)
        is Page.Review -> ReviewPage(back)
        is Page.Photo -> PhotoPage(p.file, back)
        is Page.OneRecipe -> RecipePage(p.id, back)
        is Page.Fetched -> FetchedPage(p.found, back)
        is Page.Write -> WritePage(p.id, p.text, p.picture, back)
        is Page.Stove -> CookPage(p.id, back)
        is Page.Imported -> ImportedPage(p.ids, back)
        is Page.Labels -> LabelsPage(p.ids, back)
        is Page.Leftovers -> LeftoversPage(back)
        is Page.FoundLabel -> FoundLabelPage(p.label, back)
        is Page.Converter -> ConverterPage(back)
        is Page.AiPrompts -> PromptsPage(p.recipe, back)
        is Page.HowTo -> GuidePage(back)
        is Page.Online -> OnlinePage(p.words, p.with, back)
        is Page.Web -> WebPage(p.url, p.shared, back)
        is Page.SwapList -> SwapsPage(back)
        is Page.AvoidList -> AvoidPage(back)
        is Page.Always -> AlwaysPage(back)
        is Page.KeepList -> KeepPage(back)
        is Page.AlertSettings -> AlertsPage(back)
        is Page.BackupSettings -> BackupPage(back)
        is Page.Sources -> SourcesPage(back)
        is Page.Log -> LogPage(back)
        is Page.About -> AboutPage(back)
    }
}

@Composable
private fun Tabs(store: Store, nav: Nav) {
    val k by store.kitchen.collectAsStateWithLifecycle()
    val soon = remember(k.packs, k.settings) { store.actions().soon(k).size }
    val list = k.groceries.count { !it.done }
    NavigationBar(tonalElevation = 0.dp) {
        for (t in Tab.entries) {
            val (icon, n) = when (t) {
                Tab.KITCHEN -> Ic.Kitchen to soon
                Tab.RECIPES -> Ic.Book to 0
                Tab.GROCERIES -> Ic.Cart to list
                Tab.MORE -> Ic.More to 0
            }
            NavigationBarItem(nav.tab == t, { nav.home(t) }, { Badged(icon, n) }, label = { Text(t.label) })
        }
    }
}

/** What's being cooked, above the tabs: one tap back to the step. */
@Composable
private fun OnTheStove(store: Store, nav: Nav) {
    val on by store.cooking.collectAsStateWithLifecycle()
    for (c in on.takeLast(3)) Surface(Modifier.fillMaxWidth().clickable(onClickLabel = "Back to cooking") { nav.go(Page.Stove(c.recipe)) }, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Pan, null)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.next?.let { "Step ${it + 1} of ${c.steps}" } ?: "All steps done", style = MaterialTheme.typography.bodyMedium)
            }
            Act(Ic.Close, "Stop cooking ${c.title}") { store.offStove(c.recipe) }
        }
    }
}

@Composable
private fun Badged(icon: ImageVector, n: Int) {
    BadgedBox({ if (n > 0) Badge { Text("$n") } }) { Icon(icon, null) }
}

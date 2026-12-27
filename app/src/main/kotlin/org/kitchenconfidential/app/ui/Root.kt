// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
    class SetupFile(val rows: List<SetupRow>) : Page()
    class Review : Page()
    class Photo(val file: String) : Page()
    class OneRecipe(val id: String) : Page()
    class Fetched(val found: Recipes.Found) : Page()
    class Write(val id: String? = null, val text: String = "") : Page()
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

/** Where the person is: a tab, and the pages opened on top of it. */
@Stable
class Nav {
    var tab by mutableStateOf(Tab.KITCHEN)
    val pages = mutableStateListOf<Page>()
    /** The kitchen tab shows only what to use soon. */
    var soon by mutableStateOf(false)
    /** The recipes tab shows what uses this food. */
    var use by mutableStateOf<String?>(null)

    fun go(p: Page) { pages.add(p) }
    fun back() { if (pages.isNotEmpty()) pages.removeAt(pages.size - 1) }
    fun swap(p: Page) { back(); go(p) }
    fun home(t: Tab) { pages.clear(); tab = t }
    fun recipesWith(food: String) { use = food; home(Tab.RECIPES) }

    /** Text shared to the app: a link to a recipe page, or the recipe itself. */
    fun incoming(text: String) {
        val url = Regex("https?://\\S+").find(text)?.value?.trimEnd('.', ',', ')')
        tab = Tab.RECIPES
        if (url != null && text.length < url.length + 400) go(Page.Web(url.replaceFirst("http://", "https://"), shared = true)) else go(Page.Write(text = text))
    }

    /** A file shared to the app or opened from it: a recipe, a setup file, or a backup. */
    suspend fun incoming(store: Store, from: Uri) {
        val f = Files.read(store.app, from) ?: return store.say("That file couldn't be opened")
        when {
            f.zip -> { home(Tab.MORE); go(Page.BackupSettings()); pending = from }
            f.name.endsWith(".csv", true) || f.name.endsWith(".tsv", true) || f.text.lineSequence().firstOrNull()?.lowercase()?.let { l -> "name" in l && ("," in l || "\t" in l) && "{" !in l } == true -> {
                val rows = Setup.parse(f.text, store.book, store.today())
                if (rows.isEmpty()) store.say("There's nothing in that file to add") else { home(Tab.KITCHEN); go(Page.SetupFile(rows)) }
            }
            Regex("@[^\\s@{]*[^@{\\n]*\\{[^}]*\\}").containsMatchIn(f.text) -> {
                val c = store.recipes.save("shared:" + Names.key(Cook.parse(f.text, f.name.substringBeforeLast('.')).title).replace(' ', '-').take(60), "shared", f.text.let { t -> if ("title" in Cook.parse(t).meta) t else Cook.withMeta(t, mapOf("title" to f.name.substringBeforeLast('.'))) })
                home(Tab.RECIPES)
                go(Page.OneRecipe(c.id))
                store.say("Saved: ${c.title}")
            }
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
        bottomBar = { if (top == null) Tabs(store, nav) },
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
        is Page.SetupFile -> SetupFilePage(p.rows, back)
        is Page.Review -> ReviewPage(back)
        is Page.Photo -> PhotoPage(p.file, back)
        is Page.OneRecipe -> RecipePage(p.id, back)
        is Page.Fetched -> FetchedPage(p.found, back)
        is Page.Write -> WritePage(p.id, p.text, back)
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

@Composable
private fun Badged(icon: ImageVector, n: Int) {
    BadgedBox({ if (n > 0) Badge { Text("$n") } }) { Icon(icon, null) }
}

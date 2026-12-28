// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** Every recipe on the phone, held against what's in the kitchen. */
@Composable
fun RecipesTab() {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val busy by store.recipes.busy.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableStateOf(Show.NOW) }
    var meal by rememberSaveable { mutableStateOf<Meal?>(null) }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var quick by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val today = store.today()
    val soonFirst = store.look.soonFirst

    // Worked out away from the screen; the last answer stays up until the next one is ready.
    val lists by produceState<Map<Show, List<Standing>>?>(null, cards, k.packs, k.foods, k.favorites, k.hidden, k.mySwaps, k.swapsOff, k.avoid, k.settings, meal, nav.use, favorites, quick, query, today, soonFirst) {
        val c = cards ?: return@produceState
        if (query.isNotEmpty()) delay(180)
        val use = nav.use
        value = withContext(Dispatchers.Default) {
            val t0 = System.currentTimeMillis()
            store.matcher(k).lists(c, meal, use, k.favorites, favorites, k.hidden, query, if (quick) 30 else null, soonFirst = soonFirst).also {
                val ms = System.currentTimeMillis() - t0
                if (ms > 1500) Logs.add("slow", "Checking ${c.size} recipes against ${k.packs.size} items took $ms ms")
            }
        }
    }
    val shown = lists?.get(show)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            item(key = "head") { Head("Recipes") { Act(Ic.Web, "Look online") { nav.go(Page.Online(query)) } } }
            item(key = "find") { Find(query, "A dish or an ingredient", Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) { query = it } }
            item(key = "shows") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in Show.entries) {
                        val n = lists?.get(s)?.size
                        val on = s == show
                        Column(
                            Modifier.clipCard().background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest).clickable { show = s }.widthIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            val c = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            Text(n?.toString() ?: "…", style = MaterialTheme.typography.headlineSmall, color = c)
                            Text(s.label, style = MaterialTheme.typography.labelLarge, color = c)
                        }
                    }
                }
            }
            item(key = "filters") { Filters(k, store, meal, { meal = it }, favorites, { favorites = it }, quick, { quick = it }) }
            if (busy != null) item(key = "busy") { Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(busy ?: "") } }
            if (shown == null) item(key = "wait") { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() } }
            else if (shown.isEmpty()) item(key = "none") { None(show, k.packs.isEmpty(), lists.orEmpty()) { show = it } }
            else items(shown, key = { it.card.id }) { s -> RecipeRow(s, k, store, today) { nav.go(Page.OneRecipe(s.card.id)) } }
            if (shown != null) item(key = "more") {
                Ticket(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), onClick = { nav.go(Page.Online(query)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ic.Web, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Look online", style = MaterialTheme.typography.titleMedium)
                            Text("Search the Cooklang index by what you have, or browse recipe sites and save from them.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        ExtendedFloatingActionButton({ adding = true }, Modifier.align(Alignment.BottomEnd).padding(16.dp).lift(), containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Icon(Ic.Add, null); Spacer(Modifier.width(8.dp)); Text("Add a recipe", style = MaterialTheme.typography.titleMedium)
        }
    }
    // Kept here: the sheet is gone by the time the file is picked.
    val open = rememberFilesPicker { nav.incoming(store, it) }
    if (adding) AddSheet({ open(listOf("*/*")) }) { adding = false }
}

@Composable
private fun Filters(k: Kitchen, store: Store, meal: Meal?, onMeal: (Meal?) -> Unit, favorites: Boolean, onFavorites: (Boolean) -> Unit, quick: Boolean, onQuick: (Boolean) -> Unit) {
    val nav = LocalNav.current
    var meals by remember { mutableStateOf(false) }
    var uses by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            FilterChip(meal != null, { meals = true }, { Text(meal?.label ?: "Any meal") }, trailingIcon = { Icon(Ic.Down, null, Modifier.size(18.dp)) })
            DropdownMenu(meals, { meals = false }) {
                DropdownMenuItem({ Text("Any meal") }, { meals = false; onMeal(null) })
                for (m in Meal.entries) DropdownMenuItem({ Text(m.label) }, { meals = false; onMeal(m) })
            }
        }
        Box {
            val use = nav.use?.let { store.book[it] }
            FilterChip(use != null, { if (use != null) nav.use = null else uses = true }, { Text(if (use != null) "Uses ${use.name.lowercase()}" else "Use up…") }, trailingIcon = { Icon(if (use != null) Ic.Close else Ic.Down, null, Modifier.size(18.dp)) })
            DropdownMenu(uses, { uses = false }) {
                val soon = store.actions().soon(k, 7).filter { !it.meal }.distinctBy { it.food }
                if (soon.isEmpty()) DropdownMenuItem({ Text("Nothing runs out this week") }, { uses = false }, enabled = false)
                for (p in soon.take(12)) store.book[p.food]?.let { f -> DropdownMenuItem({ Text("${f.name} (${Days.near(p.expires!!, store.today())})") }, { uses = false; nav.use = f.key }) }
            }
        }
        FilterChip(store.look.soonFirst, { store.look.soonFirst = !store.look.soonFirst }, { Text("Expiring first") }, leadingIcon = { Icon(Ic.Clock, null, Modifier.size(18.dp)) })
        FilterChip(favorites, { onFavorites(!favorites) }, { Text("Favorites") }, leadingIcon = { Icon(if (favorites) Ic.HeartFull else Ic.Heart, null, Modifier.size(18.dp)) })
        FilterChip(quick, { onQuick(!quick) }, { Text("30 minutes") })
    }
}

/** An empty list says why, and where there is something. */
@Composable
private fun None(show: Show, empty: Boolean, lists: Map<Show, List<Standing>>, onShow: (Show) -> Unit) {
    val next = Show.entries.firstOrNull { it.ordinal > show.ordinal && !lists[it].isNullOrEmpty() }
    Empty(
        if (empty) "The kitchen is empty" else if (show == Show.ALL) "No recipes" else "Nothing under \"${show.label}\"",
        if (empty) "Put in what you have on the Kitchen tab, and this shows what you can make." else if (show == Show.ALL) "Nothing matches. Take off a filter, or look online." else "Nothing fits with what's in the kitchen and these filters.",
    ) { if (next != null && !empty) Quiet("${next.label}: ${lists[next]!!.size}") { onShow(next) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecipeRow(s: Standing, k: Kitchen, store: Store, today: Int, onClick: () -> Unit) {
    val c = s.card
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp)) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (c.id in k.favorites) Icon(Ic.HeartFull, "Favorite", Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.error)
            }
            Text(listOfNotNull(c.minutes?.let { span(it) }, c.servings?.let { "serves ${Num.show(it)}" }, Recipes.from(c), k.made[c.id]?.let { "made ${Days.near(it.last, today)}" }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (f in s.soon.take(2)) Tag("Uses up " + (store.book[f]?.name?.lowercase() ?: f), Tone.SOON)
                val bad = s.short.filter { it.got != Got.SWAP }
                val swaps = s.short.filter { it.got == Got.SWAP }
                if (s.missing == 0 && s.soon.isEmpty()) Tag("You have everything", Tone.GOOD)
                for (x in bad.take(2)) Tag((if (x.got == Got.SHORT) "Low on " else "No ") + x.need.name.lowercase(), Tone.BAD)
                if (bad.size > 2) Tag("+${bad.size - 2} missing", Tone.BAD)
                for (x in swaps.take(2)) Tag(x.need.name.lowercase() + " → " + swapName(x.swap, store), Tone.SWAP)
                if (swaps.size > 2) Tag("+${swaps.size - 2} swaps", Tone.SWAP)
            }
        }
        if (c.image != null) Picture(c.image, Modifier.padding(start = 12.dp).size(76.dp).clipCard(), 200)
    }
}

fun swapName(o: Option?, store: Store): String = o?.here?.joinToString(" + ") { store.book[it]?.name?.lowercase() ?: it } ?: ""

/** 95 -> "1 h 35 min" */
fun span(minutes: Int): String = if (minutes < 60) "$minutes min" else if (minutes >= 2880) "${minutes / 1440} days" else "${minutes / 60} h" + if (minutes % 60 == 0) "" else " ${minutes % 60} min"

/** The ways to add a recipe. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSheet(onFile: () -> Unit, onClose: () -> Unit) {
    val nav = LocalNav.current
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            Text("Add a recipe", style = MaterialTheme.typography.headlineSmall)
            Item("Search recipes online", "Or browse Budget Bytes, RecipeTin Eats and Skinnytaste here and tap Save", Ic.Web, onClick = { onClose(); nav.go(Page.Online()) })
            Item("Type, paste or photograph one", "A cookbook page, a card, a message", Ic.Edit, onClick = { onClose(); nav.go(Page.Write()) })
            Item("Open recipe files", "Shared ones or your own (.cook), as many as you like at once", Ic.File, onClick = { onClose(); onFile() })
            Item("Have an AI app make the file", "From a link, a photo or a message, with a prompt to copy", Ic.Robot, onClick = { onClose(); nav.go(Page.AiPrompts(recipe = true)) })
            Item("Scan a recipe's QR code", "From another phone with this app", Ic.Qr, onClick = { onClose(); nav.go(Page.Scan()) })
            Note("From a browser, use Share and pick Kitchen Confidential.")
        }
    }
}

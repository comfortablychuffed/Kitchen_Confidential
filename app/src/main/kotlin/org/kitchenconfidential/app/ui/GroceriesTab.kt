// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.core.*

/** What to buy, by section of the store. Checking something off puts it in the kitchen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroceriesTab() {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var edit by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var stores by remember { mutableStateOf(false) }
    val lows = remember(k.packs, k.events, k.groceries, k.keep, k.notNow, k.foods) { store.actions().low(k) }
    val open = k.groceries.filter { !it.done }
    val done = k.groceries.filter { it.done }
    val groups = remember(open, k.foods) { open.groupBy { store.book[it.food]?.category ?: Category.OTHER }.toSortedMap(compareBy { it.ordinal }).mapValues { (_, l) -> l.sortedBy { it.name.lowercase() } } }

    /** "2 lb ground beef" is an amount and a name. */
    fun add(typed: String, food: Food? = null) {
        val l = Lines.parse(typed).firstOrNull()
        val name = food?.name ?: l?.name?.ifBlank { typed } ?: typed
        if (name.isNotBlank()) store.act { need(it, name.trim(), food?.key ?: book.match(name)?.key, l?.amt?.takeIf { a -> food == null && !(a.u == U.EACH && a.n == 1.0) }) }
        text = ""
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item(key = "head") {
                // The heading lines up with the other tabs'.
                Head("Groceries", modifier = Modifier.offset(x = (-2).dp)) {
                    Act(Ic.Store, "Where you're shopping") { stores = true }
                    Act(Ic.Share, "Share the list", enabled = open.isNotEmpty()) { Files.shareText(app, store.actions().listText(k), "Grocery list") }
                    Box {
                        Act(Ic.Menu, "More") { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Clear what's checked") }, { menu = false; store.act("Cleared") { clearDone(it) } }, enabled = done.isNotEmpty())
                            DropdownMenuItem({ Text("Clear the whole list") }, { menu = false; store.act("Cleared the list") { it.copy(groceries = emptyList()) } }, enabled = k.groceries.isNotEmpty())
                        }
                    }
                }
            }
            if (k.settings.store != null) item(key = "store") { Note("Shopping at ${k.settings.store}") }
            if (open.isEmpty() && done.isEmpty() && lows.isEmpty()) item(key = "none") {
                Empty("The list is empty", "Type below, or tap \"Add missing\" on a recipe. Things you run low on show up here by themselves.")
            }
            for ((c, l) in groups) {
                stickyHeader(key = "c-${c.key}") { Section(c.label) }
                items(l, key = { it.id }) { g ->
                    Row(Modifier.animateItem().fillMaxWidth().clickable { edit = g.id }.heightIn(min = 54.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(false, { store.act(if (g.food != null) "${g.name}: in the kitchen now" else "${g.name}: checked off") { check(it, g.id) } })
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (g.why.isNotEmpty()) Text(g.why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        g.amt?.let { a -> Text(a.show().ifEmpty { "1" }, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            if (lows.isNotEmpty()) {
                item(key = "low") {
                    Section("Low or out", count = lows.size) { TextButton({ store.act("Added ${lows.size}") { x -> lows.fold(x) { y, l -> need(y, l.name, l.food) } } }) { Text("Add all") } }
                }
                items(lows, key = { "low-${it.food}" }) { l ->
                    Row(Modifier.animateItem().fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(l.name, style = MaterialTheme.typography.titleMedium)
                            Text(l.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Act(Ic.Close, "Not now: ${l.name}", tint = MaterialTheme.colorScheme.outline) { store.act("${l.name}: not for two weeks") { notNow(it, l.food) } }
                        FilledTonalIconButton({ store.act { need(it, l.name, l.food) } }) { Icon(Ic.Add, "Add ${l.name}") }
                    }
                }
            }
            if (done.isNotEmpty()) {
                item(key = "done") { Section("In the cart", count = done.size) { TextButton({ store.act("Cleared") { clearDone(it) } }) { Text("Clear") } } }
                items(done, key = { it.id }) { g ->
                    val p = g.packs.firstNotNullOfOrNull { id -> k.packs.firstOrNull { it.id == id } }
                    Row(Modifier.animateItem().fillMaxWidth().clickable(enabled = p != null) { p?.let { nav.go(Page.EditItem(it.id)) } }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(true, { store.act { uncheck(it, g.id) } })
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(g.name, style = MaterialTheme.typography.bodyLarge, textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (p != null) Text(listOfNotNull((if (g.packs.size > 1) "${g.packs.size} × " else "") + p.size.show().ifEmpty { "1" }, p.price?.let { money(it) }, "tap to fix").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        val hints = remember(text) { if (text.trim().length < 2) emptyList() else store.book.search(Lines.parse(text).firstOrNull()?.name?.ifBlank { text } ?: text, 8) }
        if (hints.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val amt = Lines.parse(text).firstOrNull()?.amt
            for (f in hints) SuggestionChip({ store.act { need(it, f.name, f.key, amt?.takeIf { a -> !(a.u == U.EACH && a.n == 1.0) }) }; text = "" }, { Text(f.name) })
        }
        Row(Modifier.padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                text, { text = it }, Modifier.weight(1f), placeholder = { Text("Add: milk, 2 lb ground beef…") }, singleLine = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add(text) }),
            )
            Spacer(Modifier.width(6.dp))
            FilledIconButton({ add(text) }, enabled = text.isNotBlank()) { Icon(Ic.Add, "Add") }
        }
    }
    edit?.let { id -> k.groceries.firstOrNull { it.id == id }?.let { EditGrocery(it) { edit = null } } }
    if (stores) StorePicker { stores = false }
}

@Composable
private fun EditGrocery(g: Grocery, onClose: () -> Unit) {
    val store = LocalStore.current
    var name by remember { mutableStateOf(g.name) }
    val amt = remember { AmountText(g.amt) }
    AlertDialog(
        onClose, title = { Text(g.name, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                Field(name, "Name") { name = it }
                Amount(amt, "How much (or empty)")
                TextButton({ store.act("${g.name}: off the list") { k -> k.copy(groceries = k.groceries.filter { it.id != g.id }) }; onClose() }) { Text("Take it off the list", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton({ store.act { k -> k.copy(groceries = k.groceries.map { if (it.id == g.id) it.copy(name = name.trim().ifEmpty { g.name }, amt = amt.amt, food = if (name.trim() == g.name) g.food else book.match(name)?.key) else it }) }; onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

/** The store prices are remembered for, and whose own labels are read. */
@Composable
fun StorePicker(onClose: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var new by remember { mutableStateOf("") }
    fun pick(s: String?) { store.act { x -> x.copy(settings = x.settings.copy(store = s, stores = (x.settings.stores + listOfNotNull(s)).distinct())) }; onClose() }
    AlertDialog(
        onClose, title = { Text("Where are you shopping?", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Note("Prices are kept by store. Leave it off if you don't track them.")
                for (s in k.settings.stores) Row(Modifier.fillMaxWidth().clickable { pick(s) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(k.settings.store == s, { pick(s) })
                    Text(s, Modifier.weight(1f))
                    Act(Ic.Close, "Forget $s", tint = MaterialTheme.colorScheme.outline) { store.act { x -> x.copy(settings = x.settings.copy(store = x.settings.store.takeIf { it != s }, stores = x.settings.stores - s)) } }
                }
                Row(Modifier.fillMaxWidth().clickable { pick(null) }, verticalAlignment = Alignment.CenterVertically) { RadioButton(k.settings.store == null, { pick(null) }); Text("No store") }
                Field(new, "Another store", done = androidx.compose.ui.text.input.ImeAction.Done, onDone = { if (new.isNotBlank()) pick(new.trim()) }) { new = it }
            }
        },
        confirmButton = { TextButton({ if (new.isNotBlank()) pick(new.trim()) else onClose() }) { Text("Done") } },
    )
}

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.core.*

/** What most kitchens have, to tick off. One tap: a full one. More taps: half, a little, none. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StaplesPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val groups = remember { store.book.all.filter { it.common }.groupBy { it.category }.toSortedMap(compareBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }).mapValues { (_, l) -> l.sortedBy { it.name } } }
    val have = remember(k.packs) { k.packs.map { it.food }.toSet() }
    val ticked = remember { mutableStateMapOf<String, Double>() }
    Column(Modifier.fillMaxSize()) {
        Head("The basics", onBack)
        Note("Tap what you have. Tap again if it's half full, and again if there's only a little.", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
            for ((c, l) in groups) {
                stickyHeader(key = c.key) { Section(c.label, sticky = true) }
                items(l, key = { it.key }) { f ->
                    val left = ticked[f.key]
                    val here = f.key in have
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !here) { when (left) { null -> ticked[f.key] = 1.0; 1.0 -> ticked[f.key] = 0.5; 0.5 -> ticked[f.key] = 0.15; else -> ticked.remove(f.key) } }.heightIn(min = 48.dp).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (left != null || here) Ic.DoneFull else Ic.Circle, null, tint = if (left != null || here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                        Spacer(Modifier.width(14.dp))
                        Text(f.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (here) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        if (here) Tag("In the kitchen") else if (left == 0.5) Tag("Half", Tone.SOON) else if (left == 0.15) Tag("A little", Tone.SOON)
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
        Bottom {
            Wide(if (ticked.isEmpty()) "Tick what you have" else "Add ${ticked.size}", enabled = ticked.isNotEmpty()) {
                val n = ticked.size
                store.act("Added $n") { start ->
                    ticked.entries.fold(start) { x, (food, left) -> val f = book[food]!!; add(x, NewPack(f.key, f.name, f.pack ?: Amt(1.0, U.EACH), left = left)) }
                }
                onBack()
            }
        }
    }
}

private val order = listOf(Category.SPICES, Category.BAKING, Category.OILS, Category.SAUCES, Category.DAIRY, Category.PRODUCE, Category.GRAINS, Category.CANNED, Category.MEAT, Category.SEAFOOD, Category.BAKERY, Category.FROZEN, Category.NUTS, Category.SNACKS, Category.DRINKS)

/** How to get a food list made by an AI app, and opening it. */
@Composable
fun SetupHelpPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val open = rememberFilesPicker { nav.incoming(store, it) }
    Sheet("Setup file", onBack, bottom = { Wide("Open the file", icon = Ic.File) { open(listOf("*/*")) } }) {
        Note("A list of your kitchen that's made for you, then looked over here before anything is added.")
        StepLine(1, "Film your shelves", "Go slowly, one shelf at a time, labels facing the camera. The fridge, freezer and spice drawer too. Photos work as well.")
        StepLine(2, "Send it to Claude or another AI app", "Attach the video or photos in a chat, with this text. Not every AI app can watch a video; photos work in all of them.")
        PromptText(Prompts.food, "Food list for Kitchen Confidential")
        StepLine(3, "Open the file it gives you", "Save it on this phone and open it here, or share it to this app.")
    }
}

/**
 * A setup file or a receipt, looked over before it goes in: wrong names and amounts are fixed
 * here, what isn't food stays out, and nothing is in the kitchen until "Add" is tapped.
 */
@Composable
fun SetupFilePage(start: List<SetupRow>, receipt: Receipt?, lines: List<String>, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val today = store.today()
    val rows = remember { mutableStateListOf<SetupRow>().also { it.addAll(start) } }
    /** Unticked by the person. What has a reason to stay out (SetupRow.out) isn't in here. */
    val off = remember { mutableStateListOf<Int>() }
    var edit by remember { mutableStateOf<Int?>(null) }
    var naming by remember { mutableStateOf<Int?>(null) }
    var more by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(false) }
    var shop by rememberSaveable { mutableStateOf(receipt?.let { it.store ?: store.kitchen.value.settings.store }.orEmpty()) }
    var bought by rememberSaveable { mutableStateOf(receipt?.day?.let { typed(Days.date(it)) }.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(true) }
    // Without a year it's the last one, never the next.
    val day = Days.parse(bought, today)?.let { if (it > today) Days.of(Days.date(it).minusYears(1)) else it }?.takeIf { it <= today }
    val here = remember { if (receipt == null) 0 else start.count { it.out == Setup.HERE } }
    val seen = remember { receipt?.let { store.kitchen.value.seen[Receipts.mark(it)] } }
    // Things that are here already can still learn where they're kept.
    val placeable = remember { start.filter { it.out == Setup.HERE && it.spot != null }.let { l -> if (l.isEmpty()) 0 else Setup.place(store.kitchen.value, l, store.actions()).second } }

    val asked = rows.indices.filter { rows[it].out == null && rows[it].food == null }
    val going = rows.indices.filter { rows[it].out == null && rows[it].food != null }
    val out = rows.indices.filter { rows[it].out != null }
    val take = going.filter { it !in off }

    fun add() {
        val l = take.map { rows[it].copy(day = if (receipt != null) day else rows[it].day, store = if (receipt != null) shop.trim().ifEmpty { null } else rows[it].store) }
        val left = rows.indices.filter { it !in take }.map { rows[it].copy(store = shop.trim().ifEmpty { null }) }
        val moved = placeable > 0 && place
        store.act(if (l.isEmpty()) "Set where $placeable things are kept" else "Added ${l.size} ${if (l.size == 1) "item" else "items"}") { k ->
            var x = Setup.add(k, l, this)
            if (moved) x = Setup.place(x, start.filter { it.out == Setup.HERE }, this).first
            if (receipt != null) {
                x = Receipts.remember(x, l, left)
                // Marked for three months, to notice when the same one comes again.
                x = x.copy(seen = x.seen.filterValues { it > today - 90 } + (Receipts.mark(receipt) to today))
                shop.trim().takeIf { it.isNotEmpty() && it !in x.settings.stores }?.let { s -> x = x.copy(settings = x.settings.copy(stores = x.settings.stores + s)) }
            }
            x
        }
        // To see what's there now.
        nav.home(Tab.KITCHEN)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Head(if (receipt == null) "Setup file" else "Receipt", onBack) {
            if (lines.isNotEmpty()) Box {
                Act(Ic.Menu, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Show the text that was read") }, { menu = false; raw = true }, leadingIcon = { Icon(Ic.List, null) }) }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp)) {
            if (receipt != null) item(key = "about") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(shop, "Store", Modifier.weight(1f)) { shop = it }
                    Field(bought, "Bought", Modifier.weight(1f), hint = "12/24", error = if (bought.isNotBlank() && day == null) "Try 12/24" else null) { bought = it }
                }
            }
            if (seen != null) item(key = "seen") {
                Ticket(Modifier.padding(vertical = 8.dp)) {
                    Text("Added before", style = MaterialTheme.typography.titleMedium)
                    Text("This receipt was added ${Days.near(seen, today)}." + if (take.isEmpty()) "" else " Adding it again puts ${if (take.size == 1) "this" else "these"} in the kitchen twice.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            item(key = "how") { Note((if (rows.size == 1) "1 item. " else "${rows.size} items. ") + "Tap one to fix it, untick what shouldn't go in." + if (here > 0) " ${if (here == 1) "1 is" else "$here are"} in the kitchen already, added since that day, so ${if (here == 1) "it's" else "they're"} left out." else "") }
            if (placeable > 0) item(key = "place") { Toggle("Set where things are kept", place, "$placeable of the things already in the kitchen get their spot from this file") { place = it } }
            if (asked.isNotEmpty()) {
                item(key = "s-asked") { Section("Say what these are", count = asked.size) }
                item(key = "n-asked") { Note("Left alone, they stay out." + if (receipt != null) " What you choose is remembered for this store." else "") }
                items(asked, key = { "r$it" }) { i -> LookRow(rows[i], false, today, { naming = i }) { naming = i } }
            }
            if (going.isNotEmpty()) {
                item(key = "s-going") { Section("Going in", count = take.size) { TextButton({ if (off.isEmpty()) off.addAll(going) else off.clear() }) { Text(if (off.isEmpty()) "Untick all" else "Tick all") } } }
                items(going, key = { "r$it" }) { i -> LookRow(rows[i], i !in off, today, { edit = i }) { if (it) off.remove(i) else off.add(i) } }
            }
            if (out.isNotEmpty()) {
                item(key = "s-out") { Folding("Left out", more, count = out.size, hint = { Text(out.mapNotNull { rows[it].out?.lowercase() }.distinct().take(2).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }) { more = !more } }
                if (more) items(out, key = { "r$it" }) { i ->
                    fun back() { if (rows[i].food == null) naming = i else rows[i] = rows[i].copy(out = null) }
                    LookRow(rows[i], false, today, { back() }) { back() }
                }
            }
        }
        Bottom { Wide(if (take.isEmpty() && placeable > 0 && place) "Set the locations" else "Add ${take.size} to the kitchen", enabled = (take.isNotEmpty() || (placeable > 0 && place)) && (bought.isBlank() || day != null)) { add() } }
    }
    naming?.let { i -> FoodPicker("Counts as", start = rows[i].name, note = rows[i].printed?.let { "The receipt says \"$it\"" }, onClose = { naming = null }) { f -> rows[i] = rows[i].let { r -> r.copy(food = f, out = null, place = if (r.food == null) f.place else r.place, size = if (r.size == Amt(1.0, U.EACH)) f.pack ?: r.size else r.size) }; off.remove(i); naming = null } }
    edit?.let { i -> SetupEdit(rows[i], { edit = null }) { rows[i] = it; edit = null } }
    if (raw) RawText(lines) { raw = false }
}

/** The text a receipt was read as, to see what went wrong. It may have an address in it, so it's never put in the error log. */
@Composable
fun RawText(lines: List<String>, onClose: () -> Unit) {
    val app = LocalContext.current
    Full(onClose) {
        Sheet("What was read", onClose, actions = { Act(Ic.Share, "Send it") { Files.shareFile(app, "receipt-text.txt", lines.joinToString("\n")) } }) {
            Note("If something was read wrong, sending this text along helps to find out why. Take out what's nobody's business first, like an address.")
            Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace))
        }
    }
}

/** One line of a file or a receipt: what it is, how much, and how the receipt had it. */
@Composable
private fun LookRow(r: SetupRow, on: Boolean, today: Int, onTap: () -> Unit, onTick: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onTap).heightIn(min = 60.dp).padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, onTick)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (on || r.food == null && r.out == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(r.food?.name?.takeIf { !it.equals(r.name, true) }, (if (r.count > 1) "${r.count} × " else "") + r.size.show().ifEmpty { "1" }, if (r.left < 0.97) part(r.left) + " left" else null, r.spot ?: r.place.label, r.expires?.let { Days.show(it, today) }, r.price?.let { money(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
            )
            // A squeezed name from a register, to check against the paper.
            val paper = r.printed?.takeIf { p -> p.none { it.isLowerCase() } }
            if (paper != null || r.note.isNotEmpty()) Text(listOfNotNull(paper, r.note.ifEmpty { null }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (r.out != null) Tag(r.out!!) else if (r.food == null) Tag("Counts as?", Tone.SOON)
    }
}

@Composable
private fun SetupEdit(r: SetupRow, onClose: () -> Unit, onDone: (SetupRow) -> Unit) {
    val store = LocalStore.current
    val today = store.today()
    var name by remember { mutableStateOf(r.name) }
    var food by remember { mutableStateOf(r.food) }
    val size = remember { AmountText(r.size) }
    var count by remember { mutableIntStateOf(r.count) }
    var left by remember { mutableDoubleStateOf(r.left) }
    var place by remember { mutableStateOf(r.place) }
    var date by remember { mutableStateOf(r.expires?.let { typed(Days.date(it)) } ?: "") }
    var picking by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf(r.price?.let { "%.2f".format(java.util.Locale.US, it) } ?: "") }
    val steps = listOf(1.0 to "Full", 0.75 to "¾", 0.5 to "½", 0.25 to "¼", 0.1 to "A little")
    Full(onClose) {
        Sheet("Fix", onClose, bottom = {
            Wide("Done", enabled = food != null && size.amt != null && (date.isBlank() || Days.parse(date, today) != null)) { onDone(r.copy(name = name, food = food, size = size.amt!!, count = count, left = left, place = place, expires = Days.parse(date, today), price = price.replace("$", "").trim().toDoubleOrNull(), spot = r.spot.takeIf { place == r.place })) }
        }) {
            r.printed?.let { Note("On the receipt: $it") }
            Field(name, "Name") { name = it }
            Item(food?.let { "Counts as ${it.name.lowercase()}" } ?: "What does it count as?", "How recipes will find it", Ic.Dish, onClick = { picking = true })
            Amount(size, "Size of one")
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("How many", Modifier.weight(1f)); Stepper(count) { count = it } }
            Text("How full")
            Pick(steps, steps.minBy { Math.abs(it.first - left) }, { it.second }) { left = it.first }
            Pick(Place.entries, place, { it.label }) { place = it }
            DateBox(date, today, store.actions().guess(food, place, left < 0.95, r.day ?: today)) { date = it }
            Field(price, "Price of one", hint = "3.99", number = true) { price = it }
        }
    }
    if (picking) FoodPicker("Counts as", start = name, onClose = { picking = false }) { food = it; picking = false }
}

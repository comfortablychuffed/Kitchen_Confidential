// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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

/** A setup file, looked over before it goes in: wrong names and amounts are fixed here. */
@Composable
fun SetupFilePage(start: List<SetupRow>, onBack: () -> Unit) {
    val store = LocalStore.current
    val rows = remember { mutableStateListOf<SetupRow>().also { it.addAll(start) } }
    val off = remember { mutableStateListOf<Int>() }
    var edit by remember { mutableStateOf<Int?>(null) }
    var naming by remember { mutableStateOf<Int?>(null) }
    val unknown = rows.indices.count { rows[it].food == null && it !in off }
    val take = rows.indices.filter { rows[it].food != null && it !in off }
    Column(Modifier.fillMaxSize()) {
        Head("Setup file", onBack)
        Note("${rows.size} items. Tap one to fix it, untick what's wrong." + if (unknown > 0) " $unknown need a name for what they count as." else "", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            // The ones that need something come first.
            items(rows.indices.sortedBy { if (rows[it].food == null) 0 else 1 }, key = { it }) { i ->
                val r = rows[i]
                val on = i !in off
                Row(Modifier.fillMaxWidth().clickable { if (r.food == null) naming = i else edit = i }.heightIn(min = 60.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on && r.food != null, { if (r.food == null) naming = i else if (on) off.add(i) else off.remove(i) })
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(r.food?.name?.takeIf { !it.equals(r.name, true) }, (if (r.count > 1) "${r.count} × " else "") + r.size.show().ifEmpty { "1" }, if (r.left < 0.97) part(r.left) + " left" else null, r.place.label, r.expires?.let { Days.show(it, store.today()) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                        )
                    }
                    if (r.food == null) Tag("Counts as?", Tone.SOON)
                }
            }
        }
        Bottom {
            Wide("Add ${take.size} to the kitchen", enabled = take.isNotEmpty()) {
                store.act("Added ${take.size} items") { Setup.add(it, take.map { i -> rows[i] }, this) }
                onBack()
            }
        }
    }
    naming?.let { i -> FoodPicker("Counts as", start = rows[i].name, onClose = { naming = null }) { f -> rows[i] = rows[i].copy(food = f); naming = null } }
    edit?.let { i -> SetupEdit(rows[i], { edit = null }) { rows[i] = it; edit = null } }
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
    val steps = listOf(1.0 to "Full", 0.75 to "¾", 0.5 to "½", 0.25 to "¼", 0.1 to "A little")
    Full(onClose) {
        Sheet("Fix", onClose, bottom = {
            Wide("Done", enabled = food != null && size.amt != null && (date.isBlank() || Days.parse(date, today) != null)) { onDone(r.copy(name = name, food = food, size = size.amt!!, count = count, left = left, place = place, expires = Days.parse(date, today))) }
        }) {
            Field(name, "Name") { name = it }
            Item(food?.let { "Counts as ${it.name.lowercase()}" } ?: "What does it count as?", "How recipes will find it", Ic.Dish, onClick = { picking = true })
            Amount(size, "Size of one")
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("How many", Modifier.weight(1f)); Stepper(count) { count = it } }
            Text("How full")
            Pick(steps, steps.minBy { Math.abs(it.first - left) }, { it.second }) { left = it.first }
            Pick(Place.entries, place, { it.label }) { place = it }
            DateBox(date, today, store.actions().guess(food, place, left < 0.95)) { date = it }
        }
    }
    if (picking) FoodPicker("Counts as", start = name, onClose = { picking = false }) { food = it; picking = false }
}

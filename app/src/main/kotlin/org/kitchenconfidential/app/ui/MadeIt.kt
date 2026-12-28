// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** One line of "Made it": this food, this much, unless it's switched off. */
@Stable
private class Used(food: String, val asked: String, start: Amt?, val each: Amt?, val base: Double, /** The number of the ingredient it's for. */ val ing: Int = -1) {
    var food by mutableStateOf(food)
    val first = start
    val amt = AmountText(start)
    var on by mutableStateOf(start != null)
    /** The boxes to change the amount are open. */
    var open by mutableStateOf(false)
}

/**
 * Made it: every amount that's about to leave the kitchen, to change first. Doubled it, used
 * turkey, left out the onion: that's all fixed here. `onDone` gets the leftovers that want a label.
 */
@Composable
fun MadeIt(id: String, r: Recipe, plan: Plan, onClose: () -> Unit, onDone: (labels: List<String>) -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var times by remember { mutableDoubleStateOf(plan.times) }
    var left by remember { mutableIntStateOf(0) }
    var where by remember { mutableStateOf(Place.FRIDGE) }
    var boxes by remember { mutableIntStateOf(1) }
    var picking by remember { mutableStateOf<Used?>(null) }
    var adding by remember { mutableStateOf(false) }
    val matcher = remember { store.matcher(k) }
    val lines = remember {
        mutableStateListOf<Used>().also { l ->
            r.ings.forEachIndexed { i, ing ->
                val c = matcher.check(Need.of(ing, store.book), plan.times)
                val ch = plan.choices[i]
                if (ch?.skip == true) return@forEachIndexed
                for (t in if (ch != null) matcher.take(c, plan.times, ch.swap) else matcher.take(c, plan.times)) l.add(Used(t.food, ing.name, t.amt, t.each, plan.times, i))
            }
        }
    }
    fun scale(to: Double) {
        for (l in lines) l.first?.let { l.amt.set(Amt(it.n * to / l.base, it.u).nice()) }
        times = to
    }

    /** What's in the dish, as it was made: for the leftovers and their label. */
    fun madeWith(): List<String> = r.ings.indices.flatMap { i ->
        val l = lines.filter { it.ing == i }
        when {
            plan.choices[i]?.skip == true -> emptyList()
            l.isEmpty() -> listOf(r.ings[i].name.lowercase())
            // Unticked although it had an amount: it was left out.
            else -> l.filter { it.on || it.first == null }.mapNotNull { store.book[it.food]?.name?.lowercase() }
        }
    }.plus(lines.filter { it.ing < 0 && it.on }.mapNotNull { store.book[it.food]?.name?.lowercase() }).filter { it != "water" }.distinct()

    Full(onClose) {
        Column(Modifier.fillMaxSize()) {
            Head("Made it", onClose)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.servings == null) Section("How much you made") else Spacer(Modifier.height(10.dp))
                Servings(r.servings, times, "Servings made") { scale(it) }
                Section("Taken out of the kitchen")
                if (lines.isEmpty()) Note("Nothing in this recipe is on your kitchen list.")
                for (l in lines) UsedRow(l, k, store) { picking = l }
                TextButton({ adding = true }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Something else you used") }
                Section("Leftovers")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Servings left", style = MaterialTheme.typography.titleMedium)
                        Text(if (where == Place.FREEZER) "They're kept as a finished meal, best within 3 months." else "They go in the fridge as a finished meal, good for ${Actions.LEFTOVER_DAYS} days.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Stepper(left, range = 0..40) { left = it; boxes = boxes.coerceIn(1, it.coerceAtLeast(1)) }
                }
                if (left > 0) {
                    Pick(listOf(Place.FRIDGE, Place.FREEZER), where, { it.label }) { where = it }
                    if (left > 1) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Containers", style = MaterialTheme.typography.titleMedium)
                            Text("Each is kept and labeled by itself", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Stepper(boxes, range = 1..left) { boxes = it }
                    }
                    Toggle("Make a label to print", store.look.label, "With a QR code this app scans later: what it is, when it was made, and what's in it") { store.look.label = it }
                }
                Spacer(Modifier.height(24.dp))
            }
            val bad = lines.any { it.on && it.amt.amt == null }
            Bottom {
                Wide(if (lines.none { it.on }) "Done" else "Take it out of the kitchen", enabled = !bad) {
                    val uses = lines.filter { it.on }.mapNotNull { l -> l.amt.amt?.let { Use(l.food, it, l.each.takeIf { _ -> l.amt.u == l.first?.u }) } }
                    var said = ""
                    val had = store.kitchen.value.packs.map { it.id }.toSet()
                    store.act(null) { x ->
                        val (after, changes) = cook(x, id, uses)
                        val out = changes.filter { it.text == "used up" }.map { store.book[it.food]?.name?.lowercase() ?: it.label }.distinct()
                        said = "Took out ${uses.size} ${if (uses.size == 1) "thing" else "things"}" + if (out.isEmpty()) "" else ". Used up: ${out.take(3).joinToString(", ")}" + if (out.size > 3) " and ${out.size - 3} more" else ""
                        if (left > 0) leftovers(after, r.title, left.toDouble(), id, where, boxes, madeWith()) else after
                    }
                    store.tell(said)
                    // The next time starts from the recipe as it is.
                    plan.times = 1.0
                    plan.choices.clear()
                    onDone(if (left > 0 && store.look.label) store.kitchen.value.packs.filter { it.meal && it.id !in had }.map { it.id } else emptyList())
                }
            }
        }
        picking?.let { l -> FromKitchen("Used instead", k, { picking = null }) { l.food = it; picking = null } }
        if (adding) FromKitchen("Something else you used", k, { adding = false }) { f ->
            val p = k.packs.first { it.food == f }
            lines.add(Used(f, "", Amt(if (p.size.u == U.EACH) 1.0 else Math.round(p.amt.n * 5) / 10.0, p.amt.u), null, times))
            adding = false
        }
    }
}

@Composable
private fun UsedRow(l: Used, k: Kitchen, store: Store, onSwap: () -> Unit) {
    val f = store.book[l.food]
    val here = k.packs.filter { !it.meal && l.food in store.book.line(it.food) }
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(l.on, { l.on = it; if (it && l.amt.amt == null) l.open = true })
            Column(Modifier.weight(1f).clickable(onClickLabel = "Used something else", onClick = onSwap).padding(vertical = 4.dp)) {
                Text(f?.name ?: l.asked, style = MaterialTheme.typography.titleMedium, color = if (l.on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
                val asked = l.asked.takeIf { it.isNotEmpty() && !Names.key(it).contains(Names.key(f?.name ?: "")) && !Names.key(f?.name ?: "").contains(Names.key(it)) }
                Text(listOfNotNull(asked?.let { "for the $it" }, if (here.isEmpty()) "not in the kitchen" else "you have ${leftText(here).ifEmpty { "1" }}").joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (l.on) TextButton({ l.open = !l.open }) {
                Text(l.amt.amt?.show() ?: "How much?", style = MaterialTheme.typography.titleMedium)
                Icon(if (l.open) Ic.Up else Ic.Down, "Change the amount", Modifier.size(18.dp))
            } else if (l.first == null) TextButton({ l.on = true; l.open = true }) { Text("How much?") }
        }
        if (l.on && l.open) Column(Modifier.padding(start = 48.dp)) {
            Amount(l.amt, "Amount", units = cookUnits)
            TextButton(onSwap, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Swap, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Used something else instead") }
        }
    }
}

/** Picks one of the foods that are in the kitchen. */
@Composable
fun FromKitchen(title: String, k: Kitchen, onClose: () -> Unit, onPick: (String) -> Unit) {
    val store = LocalStore.current
    var q by remember { mutableStateOf("") }
    val all = remember(k.packs) { rows(k.packs.filter { !it.meal }, store.book) }
    Full(onClose) {
        Column {
            Head(title, onClose)
            Find(q, "Search the kitchen", Modifier.padding(horizontal = 16.dp)) { q = it }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                for (r in all) if (q.isBlank() || r.name.contains(q.trim(), true) || r.packs.any { it.label.contains(q.trim(), true) }) Item(r.name, leftText(r.packs), onClick = { onPick(r.key) }) {}
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

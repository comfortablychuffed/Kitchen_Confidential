// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.util.Locale
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** A food in the kitchen: how much is left, its date, where it is, and what can be done with it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemSheet(food: String, onClose: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    val row = rows(k.packs.filter { it.food == food }, store.book).firstOrNull() ?: return
    var at by rememberSaveable { mutableStateOf(nav.pack ?: row.packs[0].id) }
    val p = row.packs.firstOrNull { it.id == at } ?: row.packs[0]
    val f = store.book[p.food]
    var gone by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }

    fun done(say: String, change: Actions.(Kitchen) -> Kitchen) {
        val last = row.packs.size == 1
        store.act(say, change)
        if (last) onClose()
    }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                p.photo?.let { Picture(File(store.photos, it).path, Modifier.padding(end = 14.dp).size(64.dp).clipCard().clickable { nav.go(Page.Photo(it)); onClose() }, 200) }
                Column(Modifier.weight(1f)) {
                    Text(row.name, style = MaterialTheme.typography.headlineSmall)
                    val sub = listOf(p.label.takeIf { !it.equals(row.name, true) }, p.size.show().takeIf { !p.meal && it != "1" }).filterNotNull().joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Act(Ic.Edit, "Edit") { nav.go(Page.EditItem(p.id)); onClose() }
            }

            if (row.packs.size > 1) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.packs.forEachIndexed { i, x ->
                    FilterChip(x.id == p.id, { at = x.id }, { Text((if (x.opened != null) "Open" else "No. ${i + 1}") + (x.expires?.let { " · ${Days.show(it, today)}" } ?: "")) })
                }
            }

            Section("How much is left")
            if (p.meal || (p.size.u == U.EACH && p.size.n <= 60)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stepper(Math.round(p.amt.n).toInt().coerceAtLeast(0), range = 0..200) { n -> if (n == 0) done("${row.name}: used up") { usedUp(it, p.id) } else store.act { setLeft(it, p.id, n.toDouble()) } }
                    Text(if (p.meal) (if (p.amt.n > 1) "servings" else "serving") else if (p.size.n > 1) "of ${Num.show(p.size.n)}" else "", style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                val steps = listOf(1.0 to "Full", 0.75 to "¾", 0.5 to "½", 0.25 to "¼", 0.1 to "A little")
                val near = steps.minBy { Math.abs(it.first - p.left) }
                Pick(steps, near, { it.second }) { s -> store.act { setLeft(it, p.id, p.size.n * s.first) } }
                if (p.left < 0.97) Note(p.amt.nice().show() + " of " + p.size.show())
            }

            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Wide(if (p.meal) "Eaten" else "Used up", Modifier.weight(1f), Ic.Check) { done("${row.name}: used up") { usedUp(it, p.id) } }
                Quiet("Tossed", Modifier.weight(1f).height(52.dp), Ic.Delete) { done("${row.name}: thrown out") { toss(it, p.id) } }
            }

            Section("Where")
            Pick(Place.entries, p.place, { it.label }) { to -> store.act(if (to == Place.FREEZER || p.place == Place.FREEZER) "${row.name}: ${if (to == Place.FREEZER) "frozen" else "thawing"}, new date" else null) { move(it, p.id, to) } }
            val spots = k.spotsIn(p.place)
            if (spots.isEmpty()) TextButton({ adding = true }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Name the spot, like \"spice cabinet\"") }
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (x in spots) FilterChip(p.spot == x.id, { store.act { putIn(it, listOf(p.id), if (p.spot == x.id) null else x.id) } }, { Text(x.name) }, leadingIcon = { Icon(Ic.Shelves, null, Modifier.size(18.dp)) })
                AssistChip({ adding = true }, { Text("New") }, leadingIcon = { Icon(Ic.Add, null, Modifier.size(18.dp)) })
            }
            k.spot(p.spot)?.photos?.firstOrNull()?.let { f -> Picture(File(store.photos, f).path, Modifier.padding(top = 6.dp).fillMaxWidth().height(120.dp).clipCard().clickable { nav.go(Page.Photo(f)); onClose() }, 700, "Picture of ${k.spot(p.spot)?.name}") }

            Section("Best by") {
                if (p.opened == null && f?.shelf?.opened != null) TextButton({ store.act("${row.name}: opened today") { open(it, p.id) } }) { Text("Opened it") }
            }
            var typing by remember(p.id, p.expires) { mutableStateOf<String?>(null) }
            val t = typing
            if (t == null) Row(Modifier.fillMaxWidth().clickable { typing = "" }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(p.expires?.let { dayText(it, today) + if (p.guessed) ", a guess" else "" } ?: "No date", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("Change", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                val d = Days.parse(t, today)
                DateBox(t, today, null, Modifier.weight(1f)) { typing = it }
                TextButton({ if (d != null) store.act { edit(it, p.copy(expires = d, guessed = false)) }; typing = null }, enabled = d != null || t.isBlank()) { Text(if (t.isBlank()) "Cancel" else "Set") }
            }
            if (p.opened != null) Note("Opened ${dayText(p.opened!!, today)}")
            if (p.meal) Note("Made ${dayText(p.added, today)}" + if (p.made.isEmpty()) "" else ", with ${p.made.joinToString(", ")}")
            if (p.note.isNotEmpty()) Note(p.note)

            if (!p.meal && f != null) {
                HorizontalDivider(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Toggle("Keep on hand", p.food in k.keep, "Suggest it when it's low or out") { on -> store.act { it.copy(keep = if (on) it.keep + p.food else it.keep - p.food) } }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Quiet("Recipes", Modifier.weight(1f), Ic.Book) { onClose(); nav.recipesWith(p.food) }
                    Quiet("Buy more", Modifier.weight(1f), Ic.ToCart) { store.act("${f.name} is on the grocery list") { need(it, f.name, f.key) } }
                }
                Prices(store, k, p, today)
            }
            if (p.meal || p.place == Place.FREEZER) Quiet(if (p.meal && row.packs.size > 1) "Labels to print" else "Label to print", Modifier.padding(top = 12.dp).fillMaxWidth(), Ic.Label) { onClose(); nav.go(Page.Labels(if (p.meal) row.packs.map { it.id } else listOf(p.id))) }
            else TextButton({ onClose(); nav.go(Page.Labels(listOf(p.id))) }, Modifier.padding(top = 6.dp), contentPadding = PaddingValues(0.dp)) { Icon(Ic.Label, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Label to print") }
            TextButton({ gone = true }, contentPadding = PaddingValues(0.dp)) { Text("Added by mistake", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (adding) EditSpot(null, p.place, { adding = false }) { n -> store.act { x -> putIn(saveSpot(x, n), listOf(p.id), n.id) } }
    if (gone) Confirm("Take it off the list?", "As if it was never added. Use \"Used up\" or \"Tossed\" for something you had.", "Take it off", danger = true, onClose = { gone = false }) { done("${row.name}: taken off") { remove(it, p.id) } }
}

@Composable
private fun Prices(store: Store, k: Kitchen, p: Pack, today: Int) {
    val l = remember(k.events, p.food) { store.actions().prices(k, p.food) }
    if (l.isEmpty()) return
    Section("Prices")
    for (x in l.take(5)) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(listOfNotNull(Days.show(x.day, today), x.store, x.size.show().ifEmpty { null }).joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(money(x.price) + if (x.each != null && x.unit == "oz") "  (${money(x.each!!)}/oz)" else "", style = MaterialTheme.typography.bodyMedium)
    }
}

fun money(d: Double): String = String.format(Locale.US, "$%.2f", d)

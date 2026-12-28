// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.kitchenconfidential.app.Message
import org.kitchenconfidential.core.*

/**
 * One ingredient of a recipe: what's in the kitchen of it, and what else would do. It opens for
 * every ingredient, also one that's here, because that one may turn out to have gone bad.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapSheet(ing: Ing, wanted: Need, amount: String, times: Double, choice: Choice?, recipe: String, onClose: () -> Unit, onPick: (Choice?) -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    val book = store.book
    val matcher = remember(k) { store.matcher(k) }
    val c = remember(matcher, wanted, times) { matcher.check(wanted, times) }
    val options = remember(matcher, wanted) { matcher.options(wanted) }
    val packs = remember(matcher, wanted) { matcher.packs(wanted) }
    val other = remember(matcher, wanted) { matcher.elsewhere(wanted) }
    val self = wanted.foods.firstOrNull()
    val name = ing.name.replaceFirstChar { it.uppercase() }
    var gone by remember { mutableStateOf<Pair<String, Message>?>(null) }

    fun bad(p: Pack) {
        val before = store.kitchen.value
        store.act { toss(it, p.id) }
        gone = p.label to Message("", before, store.kitchen.value)
    }
    fun buy(food: String?, n: String, amt: Amt?) = store.act { need(it, n, food, amt, recipe) }

    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            Text(name, style = MaterialTheme.typography.headlineSmall)
            val sub = listOf(amount, ing.note).filter { it.isNotEmpty() }.joinToString(", ")
            if (sub.isNotEmpty()) Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (packs.isNotEmpty() || gone != null) Section("In the kitchen")
            for (p in packs.take(8)) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(leftText(listOf(p)).ifEmpty { null }, k.spot(p.spot)?.name ?: p.place.label, p.expires?.let { e -> if (e < today) "past ${Days.show(e, today)}" else "good until ${Days.show(e, today)}" }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ bad(p) }) { Icon(Ic.Bad, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp)); Text("Went bad", color = MaterialTheme.colorScheme.error) }
            }
            gone?.let { (label, m) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Out of the kitchen: $label", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ store.undo(m); gone = null }) { Text("Undo") }
                }
            }

            Section(if (options.isEmpty()) "For this recipe" else "Use")
            val now = if (choice != null) choice.swap else if (c.got == Got.SWAP) c.swap else null
            val skip = choice?.skip == true
            when (c.got) {
                Got.HAVE, Got.SHORT -> Way("As written", c.using?.let { book[it]?.name }, now == null && !skip) { onPick(null) }
                Got.SKIP -> Way("As written", if (c.leaveOut) "Fine without it" else "Always there", now == null && !skip) { onPick(null) }
                else -> Way("$name, as written", "Not in the kitchen: counts as missing", (choice != null || c.got == Got.MISSING) && now == null && !skip) { onPick(if (c.got == Got.MISSING) null else Choice(null)) }
            }
            for (o in options) Way(swapName(o, store).replaceFirstChar { it.uppercase() }, about(o.swap, o.here, self, book), now?.swap?.id == o.swap.id) { onPick(Choice(o)) }
            Way("Leave it out", null, skip) { onPick(Choice(null, skip = true)) }
            if (c.got != Got.HAVE && c.got != Got.SKIP) Quiet("Put ${ing.name.lowercase().take(28)} on the grocery list", Modifier.padding(top = 6.dp).fillMaxWidth(), Ic.ToCart) { buy(self, ing.name, wanted.amt?.let { Amt(it.n * times, it.u) }); onClose(); store.say("On the grocery list: ${ing.name}") }

            if (other.isNotEmpty()) {
                Section("Would also work")
                Note("Not in the kitchen now.")
                for (s in other.take(10)) {
                    val title = s.parts.joinToString(" + ") { p -> book[p.food]?.name?.lowercase() ?: p.food }.replaceFirstChar { it.uppercase() }
                    Item(title, about(s, s.parts.map { it.food }, self, book)) {
                        Act(Ic.ToCart, "Put $title on the grocery list") { for (p in s.parts) buy(p.food, book[p.food]?.name ?: p.food, null); onClose(); store.say("On the grocery list: $title") }
                    }
                }
            }
            if (options.isEmpty() && other.isEmpty()) Note(if (wanted.foods.isEmpty()) "The app doesn't know this ingredient, so it can't say what would do instead." else "No substitutes are known for this. Add your own under More, Swaps.")
            else TextButton({ onClose(); nav.go(Page.SwapList()) }, contentPadding = PaddingValues(0.dp)) { Text("Your own swaps") }
        }
    }
}

/** How good a swap is, how much of it to use, and what to look out for. */
private fun about(s: Swap, here: List<String>, self: String?, book: FoodBook): String {
    val part = s.parts.singleOrNull()
    // "0.03 times as much" bouillon helps nobody; its note says how much.
    val how = if (part != null && part.ratio != 1.0 && part.ratio >= 0.2) "Use ${Num.show(part.ratio)} times as much" else null
    val safe = here.firstNotNullOfOrNull { SwapBook.safeTemp(book, it) }?.takeIf { it != self?.let { x -> SwapBook.safeTemp(book, x) } }
    val risk = here.flatMap { book[it]?.allergens.orEmpty() }.distinct().filter { a -> self == null || a !in book[self]?.allergens.orEmpty() }
    return listOfNotNull(
        if (s.mine) "Your swap" else if (s.level == Closeness.CLOSE) "Tastes much the same" else "Works, tastes different", how, s.note.trimEnd('.').ifEmpty { null },
        safe?.let { "Cook it to $it °F inside" }, if (risk.isEmpty()) null else "Contains " + risk.joinToString(", ") { it.label.lowercase() },
    ).joinToString(". ")
}

@Composable
private fun Way(title: String, text: String?, on: Boolean, onClick: () -> Unit) = Item(title, text, onClick = onClick) { RadioButton(on, onClick) }

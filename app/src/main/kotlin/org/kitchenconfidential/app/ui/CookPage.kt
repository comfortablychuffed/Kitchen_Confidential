// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.kitchenconfidential.core.*

/**
 * Cooking, one step at a time: ingredients to get out, then steps to check off, the one that's
 * next in large print with its amounts. How far it is stays saved until it's made or stopped.
 */
@Composable
fun CookPage(id: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val on by store.cooking.collectAsStateWithLifecycle()
    val card = cards?.firstOrNull { it.id == id }
    val text by produceState<String?>(null, id, card) { value = store.recipes.text(id) }
    val t = text
    if (card == null || t == null) {
        Column { Head("", onBack); if (cards != null && card == null) Empty("It isn't here any more", "This recipe was deleted.") }
        return
    }
    val r = remember(t) { Cook.parse(t, card.title) }
    val tasks = remember(r) { r.tasks }
    val takes = remember(r, store.book) { Uses.of(r, store.book) }
    val plan = planOf(id, r)
    val measure = store.look.measure
    val now = on.firstOrNull { it.recipe == id } ?: Cooking(id, r.title, tasks.size, plan.times, choices = plan.saved())
    val next = tasks.indices.firstOrNull { it !in now.done }
    val matcher = remember(k) { store.matcher(k) }
    val needs = remember(r, store.book) { r.ings.map { Need.of(it, store.book) } }
    val checks = remember(needs, matcher, plan.times) { needs.map { matcher.check(it, plan.times) } }
    val amounts = remember(needs, plan.times, measure) { r.ings.mapIndexed { i, ing -> Convert.ingredient(ing, plan.times, measure, store.book[needs[i].foods.firstOrNull()]).text } }
    /** What's really used for an ingredient, when it isn't what the recipe says: "½ onion". */
    val instead = r.ings.indices.map { i -> plan.swap(i, checks[i])?.let { matcher.say(checks[i], plan.times, it, measure) } }
    val notes = k.notes[id].orEmpty()
    var menu by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf<Int?>(null) }
    var noting by remember { mutableStateOf<Noting?>(null) }
    var making by rememberSaveable { mutableStateOf(false) }
    var out by rememberSaveable { mutableStateOf(now.done.isEmpty()) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    StayOn()

    // Started, or the recipe was changed since it was: then the checks belong to other steps.
    LaunchedEffect(tasks.size) {
        val had = store.cooking.value.firstOrNull { it.recipe == id }
        if (had == null) store.cook(now) else if (had.steps != tasks.size) store.cook(had.copy(steps = tasks.size, done = emptySet()))
        val at = had?.next
        if (at != null && at > 0) list.scrollToItem(BEFORE + at)
    }

    fun tick(i: Int) {
        val c = now.copy(done = if (i in now.done) now.done - i else now.done + i)
        store.cook(c)
        if (i in c.done) scope.launch { list.animateScrollToItem(BEFORE + (c.next ?: tasks.size)) }
    }

    Column(Modifier.fillMaxSize()) {
        Head(r.title, onBack) {
            Act(Ic.Scale, "Convert amounts") { nav.go(Page.Converter()) }
            Box {
                Act(Ic.Menu, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("The whole recipe") }, { menu = false; onBack(); if ((nav.pages.lastOrNull() as? Page.OneRecipe)?.id != id) nav.go(Page.OneRecipe(id)) }, leadingIcon = { Icon(Ic.Book, null) })
                    DropdownMenuItem({ Text("Made it already") }, { menu = false; making = true }, leadingIcon = { Icon(Ic.Pan, null) })
                    DropdownMenuItem({ Text("Start over") }, { menu = false; out = true; store.cook(now.copy(done = emptySet(), got = emptySet())); scope.launch { list.scrollToItem(0) } }, leadingIcon = { Icon(Ic.Refresh, null) })
                    DropdownMenuItem({ Text("Stop cooking") }, { menu = false; onBack(); store.offStove(id) }, leadingIcon = { Icon(Ic.Close, null) })
                }
            }
        }
        LinearProgressIndicator({ if (tasks.isEmpty()) 0f else now.done.size / tasks.size.toFloat() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), list, PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
            item(key = "out") {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Folding("Get out", out, count = r.ings.size, hint = { Text(if (now.got.size >= r.ings.size) "all out" else "${now.got.size} out", color = MaterialTheme.colorScheme.onSurfaceVariant) }) { out = !out }
                    if (out) {
                        Servings(r.servings, plan.times) { x -> plan.change(store, id) { times = x } }
                        r.ings.forEachIndexed { i, ing ->
                            OutRow(ing, amounts[i], checks[i], plan, i, instead[i], i in now.got, { store.cook(now.copy(got = if (i in now.got) now.got - i else now.got + i)) }) { swapping = i }
                        }
                    }
                }
            }
            item(key = "steps") {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Section("Steps", count = tasks.size)
                    NoteList(notes.filter { it.step == null }) { noting = Noting(it, null) }
                }
            }
            items(tasks.size, key = { "t$it" }) { i ->
                val task = tasks[i]
                val part = task.does.part?.takeIf { it != "Steps" && it != tasks.getOrNull(i - 1)?.does?.part }
                Column {
                    if (part != null) Text(part, Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    StepCard(i, task, i in now.done, i == next, checks, plan, { tick(i) }) {
                        // Mentioned in more than one step: the amount is for all of them together.
                        val l = takes[i].filter { plan.choices[it]?.skip != true && (instead[it] != null || amounts[it].isNotEmpty()) }
                        if (l.isNotEmpty()) Text(
                            l.joinToString("  ·  ") { x -> (instead[x]?.let { "$it (for ${r.ings[x].name})" } ?: (amounts[x] + " " + r.ings[x].name)) + if (takes.count { x in it } > 1) " in all" else "" },
                            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                        )
                        for (n in task.notes) Note(n)
                        // A long step is cut in pieces; its notes stand under the last one.
                        if (tasks.getOrNull(i + 1)?.step != task.step) NoteList(notes.filter { it.step == task.step }) { noting = Noting(it, task.step) }
                        if (i == next) TextButton({ noting = Noting(null, task.step.coerceAtLeast(0)) }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Note, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Add a note") }
                    }
                }
            }
            item(key = "end") {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 10.dp)) {
                    if (next == null) Text("That's all of it.", style = MaterialTheme.typography.headlineSmall)
                    TextButton({ noting = Noting(null, null) }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Note, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Something to remember for next time") }
                    Spacer(Modifier.height(80.dp))
                }
            }
        }
        Bottom { if (next == null) Wide("Made it", icon = Ic.Pan) { making = true } else Wide("Done with step ${next + 1}", icon = Ic.Check) { tick(next) } }
    }
    swapping?.let { i -> SwapSheet(r.ings[i], needs[i], amounts[i], plan.times, plan.choices[i], r.title, { swapping = null }) { c -> plan.change(store, id) { if (c == null) choices.remove(i) else choices[i] = c }; swapping = null } }
    noting?.let { NoteBox(id, it) { noting = null } }
    if (making) MadeIt(id, r, plan, { making = false }) { labels ->
        making = false
        onBack()
        store.offStove(id)
        if (labels.isNotEmpty()) nav.go(Page.Labels(labels))
    }
}

/** What's in the list before the first step. */
private const val BEFORE = 2

/** One thing to get out, with a box to check. */
@Composable
private fun OutRow(ing: Ing, amount: String, c: Check, plan: Plan, i: Int, instead: String?, got: Boolean, onTick: () -> Unit, onSwap: () -> Unit) {
    val m = LocalMarks.current
    val skip = plan.choices[i]?.skip == true
    val swap = plan.swap(i, c)
    Row(Modifier.fillMaxWidth().clickable(onClick = onTick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(got, { onTick() })
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(ingredient(ing, amount), style = MaterialTheme.typography.bodyLarge, textDecoration = if (skip) TextDecoration.LineThrough else null, color = if (got || skip) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            val spot = LocalStore.current.kitchen.value.let { k -> k.packs.firstOrNull { it.food == (swap?.here?.firstOrNull() ?: c.using) && it.spot != null }?.let { k.spot(it.spot)?.name } }
            if (skip) Text("Left out", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else if (instead != null) Text("Use $instead" + (spot?.let { ", in the ${it.lowercase()}" } ?: ""), style = MaterialTheme.typography.bodyMedium, color = m.onSwap)
            else if (c.got == Got.MISSING || c.got == Got.SWAP) Text("Not in the kitchen", style = MaterialTheme.typography.bodyMedium, color = m.onBad)
            else if (spot != null) Text(spot, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Act(Ic.Swap, "Something else instead of ${ing.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant, onClick = onSwap)
    }
}

/** A step to check off. The next one is large and has a frame; the ones that are done are small and gray. */
@Composable
private fun StepCard(i: Int, task: Task, done: Boolean, now: Boolean, checks: List<Check>, plan: Plan, onTick: () -> Unit, more: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(shape).background(if (now) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent)
            .then(if (now) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier).clickable(onClickLabel = if (done) "Not done yet" else "Done", onClick = onTick).padding(start = 2.dp, end = 14.dp, top = 6.dp, bottom = if (now) 10.dp else 6.dp),
    ) {
        Checkbox(done, { onTick() })
        Column(Modifier.weight(1f).padding(top = 12.dp)) {
            if (now) Text("Step ${i + 1}", Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                words(task.does, checks, plan), maxLines = if (done) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis, color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge.let { if (now) it.copy(fontSize = 20.sp, lineHeight = 29.sp) else it.copy(lineHeight = 24.sp) },
            )
            if (!done) more()
        }
    }
}

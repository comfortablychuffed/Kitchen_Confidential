// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** What the person decided about one ingredient: a swap, as written after all, or leave it out. */
class Choice(val swap: Option?, val skip: Boolean = false)

/** How much to make and what stands in for what. When the recipe is on the stove and the app was closed meanwhile, it's as it was then. */
@Composable
fun planOf(id: String, r: Recipe): Plan {
    val store = LocalStore.current
    val nav = LocalNav.current
    return remember(id, r) {
        nav.plan(id).also { p ->
            val c = if (p.ready) null else store.cooking.value.firstOrNull { it.recipe == id }
            p.ready = true
            if (c != null) {
                val m = store.matcher(store.kitchen.value)
                p.times = c.times
                for ((i, v) in c.choices) {
                    val ing = r.ings.getOrNull(i) ?: continue
                    when (v) {
                        Cooking.WRITTEN -> p.choices[i] = Choice(null)
                        Cooking.SKIP -> p.choices[i] = Choice(null, skip = true)
                        else -> m.options(Need.of(ing, store.book)).firstOrNull { it.swap.id == v }?.let { p.choices[i] = Choice(it) }
                    }
                }
            }
        }
    }
}

fun Plan.saved(): Map<Int, String> = choices.mapValues { (_, c) -> if (c.skip) Cooking.SKIP else c.swap?.swap?.id ?: Cooking.WRITTEN }

/** Changes what was decided, also for the cooking that's going on. */
fun Plan.change(store: Store, id: String?, f: Plan.() -> Unit) {
    f()
    store.cooking.value.firstOrNull { it.recipe == id }?.let { store.cook(it.copy(times = times, choices = saved())) }
}

/** What an ingredient is really made with: the swap that was picked, or the one that's needed when nothing was. */
fun Plan.swap(i: Int, c: Check): Option? = choices[i].let { ch -> if (ch != null) ch.swap else if (c.got == Got.SWAP) c.swap else null }

/** A recipe on the phone. */
@Composable
fun RecipePage(id: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val on by store.cooking.collectAsStateWithLifecycle()
    val card = cards?.firstOrNull { it.id == id }
    val text by produceState<String?>(null, id, card) { value = store.recipes.text(id) }
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var withNotes by rememberSaveable { mutableStateOf(true) }
    var making by rememberSaveable { mutableStateOf(false) }
    val t = text
    if (card == null || t == null) {
        Column { Head("", onBack); if (cards != null && card == null) Empty("It isn't here any more", "This recipe was deleted.") }
        return
    }
    val r = remember(t) { Cook.parse(t, card.title) }
    val plan = planOf(id, r)
    val fav = id in k.favorites
    val notes = k.notes[id].orEmpty()
    val sent = if (withNotes) Cook.withNotes(t, notes) else t

    Column(Modifier.fillMaxSize()) {
        Head("", onBack) {
            Act(if (fav) Ic.HeartFull else Ic.Heart, if (fav) "Not a favorite" else "Favorite", tint = if (fav) MaterialTheme.colorScheme.error else LocalContentColor.current) { store.act { it.copy(favorites = if (fav) it.favorites - id else it.favorites + id) } }
            Box {
                Act(Ic.Share, "Share") { share = true }
                DropdownMenu(share, { share = false }) {
                    DropdownMenuItem({ Text("Send the recipe file") }, { share = false; Files.shareFile(app, Backup.fileName(r.title) + ".cook", sent) }, leadingIcon = { Icon(Ic.File, null) })
                    DropdownMenuItem({ Text("Send as a message") }, { share = false; Files.shareText(app, plain(r, plan.times, store, if (withNotes) notes else emptyList()), r.title) }, leadingIcon = { Icon(Ic.Share, null) })
                    if (sent.toByteArray().size <= 1500) DropdownMenuItem({ Text("Show a QR code") }, { share = false; qr = true }, leadingIcon = { Icon(Ic.Qr, null) })
                    if (notes.isNotEmpty()) DropdownMenuItem({ Text("With my notes") }, { withNotes = !withNotes }, leadingIcon = { Checkbox(withNotes, null) })
                }
            }
            Box {
                Act(Ic.Menu, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Convert amounts") }, { menu = false; nav.go(Page.Converter()) }, leadingIcon = { Icon(Ic.Scale, null) })
                    DropdownMenuItem({ Text(if (Recipes.own(card)) "Edit" else "Edit a copy") }, { menu = false; nav.go(Page.Write(id)) }, leadingIcon = { Icon(Ic.Edit, null) })
                    if (id in k.hidden) DropdownMenuItem({ Text("Show it in the lists again") }, { menu = false; store.act { it.copy(hidden = it.hidden - id) } }, leadingIcon = { Icon(Ic.Dish, null) })
                    else DropdownMenuItem({ Text("Hide it from the lists") }, { menu = false; store.act("Hidden: ${r.title}") { it.copy(hidden = it.hidden + id) }; onBack() }, leadingIcon = { Icon(Ic.Hide, null) })
                    if (Recipes.own(card)) DropdownMenuItem({ Text("Delete") }, { menu = false; delete = true }, leadingIcon = { Icon(Ic.Delete, null) })
                }
            }
        }
        RecipeBody(r, card, plan, Modifier.weight(1f), id)
        Bottom {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r.method.any { !it.note }) {
                    Quiet("Made it", Modifier.weight(1f).height(52.dp), Ic.Pan) { making = true }
                    Wide(if (on.any { it.recipe == id }) "Keep cooking" else "Start cooking", Modifier.weight(1.3f), Ic.Steps) { nav.go(Page.Stove(id)) }
                } else Wide("Made it", icon = Ic.Pan) { making = true }
            }
        }
    }
    if (making) MadeIt(id, r, plan, { making = false }) { labels -> making = false; store.offStove(id); if (labels.isNotEmpty()) nav.go(Page.Labels(labels)) }
    if (qr) QrDialog(r.title, sent) { qr = false }
    if (delete) Confirm("Delete this recipe?", r.title, "Delete", danger = true, onClose = { delete = false }) {
        onBack()
        store.offStove(id)
        store.scope.launch { store.recipes.delete(id); store.say("Deleted ${r.title}") }
    }
}

/** A recipe found online, not saved yet. */
@Composable
fun FetchedPage(found: Recipes.Found, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val r = remember(found) { Cook.parse(found.text, found.title) }
    val plan = planOf(found.card.id, r)
    Column(Modifier.fillMaxSize()) {
        Head("", onBack)
        RecipeBody(r, found.card, plan, Modifier.weight(1f))
        Bottom { Wide("Save it", icon = Ic.Save) { store.scope.launch { val c = store.recipes.save(found.card.id, found.card.source, found.text); nav.swap(Page.OneRecipe(c.id)); store.say("Saved: ${c.title}") } } }
    }
}

/** The screen stays on while there's a recipe on it. */
@Composable
fun StayOn() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) { window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
}

/** `id` is null for a recipe that isn't saved yet: it can't have notes. */
@Composable
fun RecipeBody(r: Recipe, card: Card, plan: Plan, modifier: Modifier, id: String? = null) {
    val store = LocalStore.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val measure = store.look.measure
    val times = plan.times
    StayOn()
    val matcher = remember(k) { store.matcher(k) }
    val needs = remember(r, store.book) { r.ings.map { Need.of(it, store.book) } }
    val checks = remember(needs, matcher, times) { needs.map { matcher.check(it, times) } }
    val amounts = remember(needs, times, measure) { r.ings.mapIndexed { i, ing -> Convert.ingredient(ing, times, measure, store.book[needs[i].foods.firstOrNull()]) } }
    val notes = k.notes[id].orEmpty()
    var swapping by remember { mutableStateOf<Int?>(null) }
    var noting by remember { mutableStateOf<Noting?>(null) }

    Column(modifier.verticalScroll(rememberScrollState())) {
        if (r.image != null) Picture(r.image, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(210.dp).clipCard(), 700, r.title)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(r.title, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineMedium)
            Text(listOfNotNull(r.minutes?.let { span(it) }, card.meal.label, r.author?.takeIf { it.length < 40 } ?: Recipes.from(card)).joinToString(" · "), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.url?.let { u -> TextButton({ Files.openPage(app, u) }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Link, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(u.substringAfter("://").removePrefix("www.").substringBefore('/')) } }
            // Notes about the whole recipe are read before starting, not after the last step.
            NoteList(notes.filter { it.step == null }) { noting = Noting(it, null) }

            Section("Ingredients") { MeasureChip() }
            Servings(r.servings, times) { x -> plan.change(store, id) { this.times = x } }
            Spacer(Modifier.height(4.dp))
            var part: String? = null
            r.ings.forEachIndexed { i, ing ->
                if (ing.part != part) { part = ing.part; if (ing.part != null && ing.part != "Steps") Text(ing.part!!, Modifier.padding(top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.titleLarge) }
                IngredientRow(ing, checks[i], amounts[i].text, plan.choices[i]) { swapping = i }
            }
            if (measure != Measure.WRITTEN && amounts.any { !it.exact }) Note("What can't be turned into ${measure.label.lowercase()} is shown as written.")
            if ((measure != Measure.WRITTEN || times != 1.0) && remember(r) { Uses.saysAmounts(r) }) Note("Amounts inside the steps stay as the recipe has them.")
            val missing = checks.indices.filter { i -> (checks[i].got == Got.MISSING || checks[i].got == Got.SHORT) && plan.choices[i]?.skip != true }
            val swapped = checks.indices.filter { i -> checks[i].got == Got.SWAP && plan.choices[i]?.let { it.swap == null && !it.skip } == true }
            val buy = missing + swapped
            if (buy.isNotEmpty()) Quiet(if (buy.size == 1) "Put it on the grocery list" else "Put ${buy.size} missing on the grocery list", Modifier.padding(top = 10.dp).fillMaxWidth(), Ic.ToCart) {
                store.act("On the grocery list: ${buy.size}") { x -> buy.fold(x) { y, i -> val c = checks[i]; need(y, c.need.name, c.need.foods.firstOrNull(), c.need.amt?.let { Amt(it.n * times, it.u) }, r.title) } }
            }

            val steps = r.method
            if (steps.isNotEmpty()) Section("Method")
            var at: String? = null
            var n = 0
            var count = -1
            for (s in steps) {
                if (s.part != at) { at = s.part; n = 0; if (s.part != null && s.part != "Steps") Text(s.part!!, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge) }
                if (s.note) Note(s.text) else {
                    n++
                    count++
                    val step = count
                    Row(Modifier.padding(vertical = 8.dp)) {
                        Text("$n", Modifier.width(30.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(words(s, checks, plan), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp))
                            NoteList(notes.filter { it.step == step }) { noting = Noting(it, step) }
                        }
                    }
                }
            }
            if (steps.isEmpty()) Note("There are no steps in this one." + if (r.url != null) " The page it came from has them." else "")
            if (id != null) TextButton({ noting = Noting(null, null) }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Note, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Add a note") }
            Spacer(Modifier.height(24.dp))
        }
    }
    swapping?.let { i -> SwapSheet(r.ings[i], needs[i], amounts[i].text, times, plan.choices[i], r.title, { swapping = null }) { c -> plan.change(store, id) { if (c == null) choices.remove(i) else choices[i] = c }; swapping = null } }
    noting?.let { x -> if (id != null) NoteBox(id, x) { noting = null } }
}

/** A step, with its ingredients and times standing out and what's used instead behind them. */
@Composable
fun words(s: Step, checks: List<Check>, plan: Plan): AnnotatedString {
    val store = LocalStore.current
    val swapped = LocalMarks.current.onSwap
    val time = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        for (x in s.spans) if (x.ing >= 0) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(x.text) }
            plan.swap(x.ing, checks[x.ing])?.let { o -> withStyle(SpanStyle(color = swapped, fontWeight = FontWeight.SemiBold)) { append(" (${swapName(o, store)})") } }
        } else if (x.seconds > 0) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = time)) { append(x.text) } else append(x.text)
    }
}

/** How much to make: people to feed when the recipe says how many it serves, otherwise so many times over. */
@Composable
fun Servings(serves: Double?, times: Double, title: String = "Servings", onTimes: (Double) -> Unit) {
    if (serves == null || serves <= 0) {
        Pick(listOf(0.5, 1.0, 1.5, 2.0, 3.0), times, { Num.show(it) + "×" }, onPick = onTimes)
        return
    }
    var typing by remember { mutableStateOf(false) }
    val now = serves * times
    val same = Math.abs(times - 1) < 0.001
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(if (same) "As the recipe has it" else "The recipe is for ${Num.show(serves)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalIconButton({ onTimes(Math.max(1.0, Math.ceil(now - 0.001) - 1) / serves) }, enabled = now > 1.001) { Icon(Ic.Remove, "Fewer servings") }
        Text(Num.show(now), Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Type the number of servings") { typing = true }.widthIn(min = 52.dp).padding(horizontal = 6.dp, vertical = 8.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall, color = if (same) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
        FilledTonalIconButton({ onTimes((Math.floor(now + 0.001) + 1) / serves) }, enabled = now < 500) { Icon(Ic.Add, "More servings") }
    }
    fun number(t: String) = Num.read(t)?.first?.takeIf { it > 0 && it <= 500 }
    if (typing) AskText("How many servings?", Num.show(now), "Servings", "Set", number = true, note = "The recipe is for ${Num.show(serves)}. Every amount follows, and so does what \"Made it\" takes out of the kitchen.", okay = { number(it) != null }, onClose = { typing = false }) { onTimes(number(it)!! / serves) }
}

/** The unit amounts are shown in, for every recipe until it's changed back. */
@Composable
fun MeasureChip() {
    val look = LocalStore.current.look
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(look.measure != Measure.WRITTEN, { open = true }, { Text(if (look.measure == Measure.WRITTEN) "Units" else look.measure.label) }, leadingIcon = { Icon(Ic.Scale, null, Modifier.size(18.dp)) }, trailingIcon = { Icon(Ic.Down, null, Modifier.size(18.dp)) })
        DropdownMenu(open, { open = false }) {
            for (m in Measure.entries) DropdownMenuItem({ Text(if (m == Measure.WRITTEN) m.label else "All in ${m.label.lowercase()}") }, { open = false; look.measure = m }, leadingIcon = { Icon(if (look.measure == m) Ic.Done else Ic.Circle, null) })
        }
    }
}

@Composable
private fun IngredientRow(ing: Ing, c: Check, amount: String, choice: Choice?, onClick: () -> Unit) {
    val store = LocalStore.current
    val m = LocalMarks.current
    val swap = if (choice != null) choice.swap else if (c.got == Got.SWAP) c.swap else null
    val out = choice?.skip == true
    val (icon, tint) = when {
        out -> Ic.Block to MaterialTheme.colorScheme.outline
        swap != null -> Ic.Swap to m.onSwap
        c.got == Got.HAVE -> Ic.Done to MaterialTheme.colorScheme.primary
        c.got == Got.SKIP && !c.leaveOut -> Ic.Done to MaterialTheme.colorScheme.outline
        c.got == Got.SKIP -> Ic.Circle to MaterialTheme.colorScheme.outline
        else -> Ic.Close to m.onBad
    }
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Substitutes", onClick = onClick).heightIn(min = 44.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp), tint = tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(ingredient(ing, amount), style = MaterialTheme.typography.bodyLarge)
            val line = when {
                out -> "Left out"
                swap != null -> "Use ${swapName(swap, store)} instead"
                c.got == Got.SHORT -> "Low: " + have(c)
                c.got == Got.MISSING || c.got == Got.SWAP -> "Not in the kitchen"
                c.got == Got.SKIP && c.leaveOut -> "Fine without it"
                else -> null
            }
            if (line != null) Text(line, style = MaterialTheme.typography.bodyMedium, color = if (swap != null) m.onSwap else if (c.got == Got.MISSING || c.got == Got.SHORT || (c.got == Got.SWAP && !out)) m.onBad else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Ic.Next, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

/** "**1 lb** ground beef, lean" */
@Composable
fun ingredient(ing: Ing, amount: String): AnnotatedString = buildAnnotatedString {
    if (amount.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(amount); append(" ") }
    append(ing.name)
    if (ing.or.isNotEmpty()) append(" or " + ing.or.joinToString(" or "))
    if (ing.note.isNotEmpty()) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(", " + ing.note) }
}

@Composable
private fun have(c: Check): String {
    val store = LocalStore.current
    val f = store.book[c.using]
    val h = c.have ?: return "not enough"
    val a = c.need.amt?.u?.let { u -> f?.convert(Amt(h, U.G), u) } ?: Amt(h / U.OZ.base, U.OZ)
    return "about ${a.show().ifEmpty { "1" }} here"
}

// ---- notes ---------------------------------------------------------------------------------------

/** A note being written: a new one, or `old` being changed. */
class Noting(val old: RecipeNote?, val step: Int?)

/** The person's own notes. Tapping one changes it. */
@Composable
fun NoteList(notes: List<RecipeNote>, onTap: (RecipeNote) -> Unit) {
    for (n in notes) Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer).clickable(onClickLabel = "Change this note") { onTap(n) }.padding(horizontal = 12.dp, vertical = 9.dp)) {
        Icon(Ic.Note, "Your note", Modifier.padding(top = 1.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Spacer(Modifier.width(10.dp))
        Text(n.text, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun NoteBox(recipe: String, x: Noting, onClose: () -> Unit) {
    val store = LocalStore.current
    val old = x.old
    AskText(
        if (old != null) "Your note" else if (x.step == null) "A note on this recipe" else "A note on this step", old?.text ?: "", "Note", lines = 3, okay = { old != null || it.isNotBlank() },
        note = if (old == null) "\"Less salt next time\", \"took 10 minutes longer\"" else null,
        extra = if (old == null) null else ({ TextButton({ onClose(); store.act("Note deleted") { changeNote(it, recipe, old.id, "") } }, contentPadding = PaddingValues(0.dp)) { Text("Delete it", color = MaterialTheme.colorScheme.error) } }),
        onClose = onClose,
    ) { t -> store.act { k -> if (old == null) note(k, recipe, t, x.step) else changeNote(k, recipe, old.id, t) } }
}

/** The recipe as plain words, for a message: as many servings and in the unit that's on the screen. */
fun plain(r: Recipe, times: Double, store: Store, notes: List<RecipeNote>): String = buildString {
    append(r.title).append("\n")
    r.servings?.let { append("Serves ").append(Num.show(it * times)).append("\n") }
    append("\n")
    for (i in r.ings) append("- ").append(listOf(Convert.ingredient(i, times, store.look.measure, store.book.match(i.name)).text, i.name).filter { it.isNotEmpty() }.joinToString(" ")).append(if (i.note.isEmpty()) "" else ", ${i.note}").append("\n")
    append("\n")
    r.method.forEachIndexed { n, s -> append(n + 1).append(". ").append(s.text).append("\n") }
    if (notes.isNotEmpty()) append("\n").append(notes.joinToString("\n") { n -> (n.step?.let { "Note on step ${it + 1}: " } ?: "Note: ") + n.text }).append("\n")
    r.url?.let { append("\n").append(it) }
}

// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.core.*

/** What the person decided about one ingredient: a swap, as written after all, or leave it out. */
class Choice(val swap: Option?, val skip: Boolean = false)

/** A recipe on the phone. */
@Composable
fun RecipePage(id: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val card = cards?.firstOrNull { it.id == id }
    val text by produceState<String?>(null, id, card) { value = store.recipes.text(id) }
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var making by rememberSaveable { mutableStateOf(false) }
    var times by rememberSaveable { mutableDoubleStateOf(1.0) }
    val choices = remember { mutableStateMapOf<Int, Choice>() }
    val t = text
    if (card == null || t == null) {
        Column { Head("", onBack); if (cards != null && card == null) Empty("It isn't here any more", "This recipe was deleted.") }
        return
    }
    val r = remember(t) { Cook.parse(t, card.title) }
    val fav = id in k.favorites

    Column(Modifier.fillMaxSize()) {
        Head("", onBack) {
            Act(if (fav) Ic.HeartFull else Ic.Heart, if (fav) "Not a favorite" else "Favorite", tint = if (fav) MaterialTheme.colorScheme.error else LocalContentColor.current) { store.act { it.copy(favorites = if (fav) it.favorites - id else it.favorites + id) } }
            Box {
                Act(Ic.Share, "Share") { share = true }
                DropdownMenu(share, { share = false }) {
                    DropdownMenuItem({ Text("Send the recipe file") }, { share = false; Files.shareFile(app, Backup.fileName(r.title) + ".cook", t) }, leadingIcon = { Icon(Ic.File, null) })
                    DropdownMenuItem({ Text("Send as a message") }, { share = false; Files.shareText(app, plain(r, times), r.title) }, leadingIcon = { Icon(Ic.Share, null) })
                    if (t.toByteArray().size <= 1500) DropdownMenuItem({ Text("Show a QR code") }, { share = false; qr = true }, leadingIcon = { Icon(Ic.Qr, null) })
                }
            }
            Box {
                Act(Ic.Menu, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (Recipes.own(card)) "Edit" else "Edit a copy") }, { menu = false; nav.go(Page.Write(id)) }, leadingIcon = { Icon(Ic.Edit, null) })
                    if (id in k.hidden) DropdownMenuItem({ Text("Show it in the lists again") }, { menu = false; store.act { it.copy(hidden = it.hidden - id) } }, leadingIcon = { Icon(Ic.Dish, null) })
                    else DropdownMenuItem({ Text("Hide it from the lists") }, { menu = false; store.act("Hidden: ${r.title}") { it.copy(hidden = it.hidden + id) }; onBack() }, leadingIcon = { Icon(Ic.Hide, null) })
                    if (Recipes.own(card)) DropdownMenuItem({ Text("Delete") }, { menu = false; delete = true }, leadingIcon = { Icon(Ic.Delete, null) })
                }
            }
        }
        RecipeBody(r, card, times, { times = it }, choices, Modifier.weight(1f))
        Bottom { Wide("Made it", icon = Ic.Pan) { making = true } }
    }
    if (making) MadeIt(id, r, times, choices) { making = false }
    if (qr) QrDialog(r.title, t) { qr = false }
    if (delete) Confirm("Delete this recipe?", r.title, "Delete", danger = true, onClose = { delete = false }) {
        onBack()
        store.scope.launch { store.recipes.delete(id); store.say("Deleted ${r.title}") }
    }
}

/** A recipe found online, not saved yet. */
@Composable
fun FetchedPage(found: Recipes.Found, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val r = remember(found) { Cook.parse(found.text, found.title) }
    var times by rememberSaveable { mutableDoubleStateOf(1.0) }
    val choices = remember { mutableStateMapOf<Int, Choice>() }
    Column(Modifier.fillMaxSize()) {
        Head("", onBack)
        RecipeBody(r, found.card, times, { times = it }, choices, Modifier.weight(1f))
        Bottom { Wide("Save it", icon = Ic.Save) { store.scope.launch { val c = store.recipes.save(found.card.id, found.card.source, found.text); nav.swap(Page.OneRecipe(c.id)); store.say("Saved: ${c.title}") } } }
    }
}

@Composable
fun RecipeBody(r: Recipe, card: Card, times: Double, onTimes: (Double) -> Unit, choices: MutableMap<Int, Choice>, modifier: Modifier) {
    val store = LocalStore.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    // The screen stays on while there's a recipe on it.
    val window = LocalActivity.current?.window
    DisposableEffect(window) { window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }
    val matcher = remember(k) { store.matcher(k) }
    val checks = remember(r, matcher, times) { r.ings.map { matcher.check(Need.of(it, store.book), times) } }
    var swapping by remember { mutableStateOf<Int?>(null) }

    Column(modifier.verticalScroll(rememberScrollState())) {
        if (r.image != null) Picture(r.image, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(210.dp).clipCard(), 700, r.title)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(r.title, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineMedium)
            Text(listOfNotNull(r.minutes?.let { span(it) }, card.meal.label, r.author?.takeIf { it.length < 40 } ?: Recipes.from(card)).joinToString(" · "), Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.url?.let { u -> TextButton({ Files.openPage(app, u) }, contentPadding = PaddingValues(0.dp)) { Icon(Ic.Link, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(u.substringAfter("://").removePrefix("www.").substringBefore('/')) } }

            Section("Ingredients") { r.servings?.let { Text("Serves ${Num.show(it * times)}", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            Pick(listOf(0.5, 1.0, 1.5, 2.0, 3.0), times, { Num.show(it) + "×" }, onPick = onTimes)
            var part: String? = null
            r.ings.forEachIndexed { i, ing ->
                if (ing.part != part) { part = ing.part; if (ing.part != null && ing.part != "Steps") Text(ing.part!!, Modifier.padding(top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.titleLarge) }
                IngredientRow(ing, checks[i], choices[i], times) { swapping = i }
            }
            val missing = checks.indices.filter { i -> (checks[i].got == Got.MISSING || checks[i].got == Got.SHORT) && choices[i]?.skip != true }
            val swapped = checks.indices.filter { i -> checks[i].got == Got.SWAP && choices[i]?.let { it.swap == null && !it.skip } == true }
            val buy = missing + swapped
            if (buy.isNotEmpty()) Quiet(if (buy.size == 1) "Put it on the grocery list" else "Put ${buy.size} missing on the grocery list", Modifier.padding(top = 10.dp).fillMaxWidth(), Ic.ToCart) {
                store.act("On the grocery list: ${buy.size}") { x -> buy.fold(x) { y, i -> val c = checks[i]; need(y, c.need.name, c.need.foods.firstOrNull(), c.need.amt?.let { Amt(it.n * times, it.u) }, r.title) } }
            }

            val steps = r.method
            if (steps.isNotEmpty()) Section("Method")
            var at: String? = null
            var n = 0
            for (s in steps) {
                if (s.part != at) { at = s.part; n = 0; if (s.part != null && s.part != "Steps") Text(s.part!!, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleLarge) }
                val words = buildAnnotatedString {
                    for (x in s.spans) if (x.ing >= 0) {
                        val c = choices[x.ing]
                        val o = if (c == null) checks[x.ing].swap?.takeIf { checks[x.ing].got == Got.SWAP } else c.swap
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(x.text) }
                        if (o != null) withStyle(SpanStyle(color = LocalMarks.current.onSwap, fontWeight = FontWeight.SemiBold)) { append(" (${swapName(o, store)})") }
                    } else if (x.seconds > 0) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)) { append(x.text) } else append(x.text)
                }
                if (s.note) Note(s.text) else {
                    n++
                    Row(Modifier.padding(vertical = 8.dp)) {
                        Text("$n", Modifier.width(30.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp))
                    }
                }
            }
            if (steps.isEmpty()) Note("There are no steps in this one." + if (r.url != null) " The page it came from has them." else "")
            Spacer(Modifier.height(24.dp))
        }
    }
    swapping?.let { i -> SwapSheet(r.ings[i], checks[i], choices[i], { swapping = null }) { c -> if (c == null) choices.remove(i) else choices[i] = c; swapping = null } }
}

@Composable
private fun IngredientRow(ing: Ing, c: Check, choice: Choice?, times: Double, onClick: () -> Unit) {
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
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 44.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp), tint = tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(buildAnnotatedString {
                val a = ing.amount(times)
                if (a.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(a); append(" ") }
                append(ing.name)
                if (ing.or.isNotEmpty()) append(" or " + ing.or.joinToString(" or "))
                if (ing.note.isNotEmpty()) withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(", " + ing.note) }
            }, style = MaterialTheme.typography.bodyLarge)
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
        if (c.options.isNotEmpty() && swap == null || (c.options.size > 1 && swap != null)) Icon(Ic.Next, "Choices", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
private fun have(c: Check): String {
    val store = LocalStore.current
    val f = store.book[c.using]
    val h = c.have ?: return "not enough"
    val a = c.need.amt?.u?.let { u -> f?.convert(Amt(h, U.G), u) } ?: Amt(h / U.OZ.base, U.OZ)
    return "about ${a.show().ifEmpty { "1" }} here"
}

/** What else could stand in for an ingredient, and what changes when it does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwapSheet(ing: Ing, c: Check, choice: Choice?, onClose: () -> Unit, onPick: (Choice?) -> Unit) {
    val store = LocalStore.current
    val book = store.book
    val self = c.need.foods.firstOrNull()
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            Text(ing.name.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.headlineSmall)
            val now = if (choice != null) choice.swap else if (c.got == Got.SWAP) c.swap else null
            if (c.got == Got.HAVE || c.got == Got.SHORT) Way("As written", c.using?.let { book[it]?.name }, now == null && choice?.skip != true) { onPick(null) }
            else if (c.got == Got.MISSING || c.got == Got.SWAP) Way("Buy it", "Counts as missing", choice != null && choice.swap == null && !choice.skip) { onPick(Choice(null)) }
            for (o in c.options) {
                val safe = o.here.firstNotNullOfOrNull { SwapBook.safeTemp(book, it) }?.takeIf { it != self?.let { s -> SwapBook.safeTemp(book, s) } }
                val part = o.swap.parts.singleOrNull()
                val how = if (part != null && part.ratio != 1.0) "Use ${Num.show(part.ratio)} times as much" else null
                val risk = o.here.flatMap { book[it]?.allergens.orEmpty() }.distinct().filter { a -> self == null || a !in book[self]?.allergens.orEmpty() }
                Way(
                    swapName(o, store).replaceFirstChar { it.uppercase() },
                    listOfNotNull(if (o.swap.mine) "Your swap" else if (o.swap.level == Closeness.CLOSE) "Tastes much the same" else "Works, tastes different", how, o.swap.note.ifEmpty { null }, safe?.let { "Cook it to $it °F inside" }, if (risk.isEmpty()) null else "Contains " + risk.joinToString(", ") { it.label.lowercase() }).joinToString(". "),
                    now == o,
                ) { onPick(Choice(o)) }
            }
            Way("Leave it out", null, choice?.skip == true) { onPick(Choice(null, skip = true)) }
            if (c.options.isEmpty()) Note("Nothing in the kitchen stands in for it. You can add your own swaps under More.")
        }
    }
}

@Composable
private fun Way(title: String, text: String?, on: Boolean, onClick: () -> Unit) = Item(title, text, onClick = onClick) { RadioButton(on, onClick) }

/** The recipe as plain words, for a message. */
fun plain(r: Recipe, times: Double): String = buildString {
    append(r.title).append("\n")
    r.servings?.let { append("Serves ").append(Num.show(it * times)).append("\n") }
    append("\n")
    for (i in r.ings) append("- ").append(listOf(i.amount(times), i.name).filter { it.isNotEmpty() }.joinToString(" ")).append(if (i.note.isEmpty()) "" else ", ${i.note}").append("\n")
    append("\n")
    r.method.forEachIndexed { n, s -> append(n + 1).append(". ").append(s.text).append("\n") }
    r.url?.let { append("\n").append(it) }
}

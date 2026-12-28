// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.BuildConfig
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

// ---- converting amounts --------------------------------------------------------------------------

/** One amount in every unit a kitchen uses. Between volume and weight it takes the food. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConverterPage(onBack: () -> Unit) {
    val store = LocalStore.current
    var n by rememberSaveable { mutableStateOf("1") }
    var u by rememberSaveable { mutableStateOf(U.CUP) }
    var of by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var heat by rememberSaveable { mutableStateOf("350") }
    var fahrenheit by rememberSaveable { mutableStateOf(true) }
    val food = store.book[of]
    val a = Num.read(n)?.takeIf { it.first > 0 && it.third.isBlank() }?.let { Amt(it.first, u) }
    Sheet("Convert", onBack) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Field(n, "Amount", Modifier.weight(1f), number = true, error = if (n.isNotBlank() && a == null) "A number" else null) { n = it }
            Drop(Convert.units, u, ::unitFull, Modifier.weight(1.4f)) { u = it }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (x in listOf("¼", "⅓", "½", "⅔", "¾", "1", "1½", "2", "3", "4")) FilterChip(n == x, { n = x }, { Text(x) })
        }
        if (a != null) {
            val all = Convert.all(a, food)
            for ((title, l) in listOf("Volume" to all.filter { it.u.kind == Kind.VOLUME }, "Weight" to all.filter { it.u.kind == Kind.MASS }).let { if (u.kind == Kind.MASS) it.reversed() else it }) {
                Section(title + if (food != null && (title == "Weight") != (u.kind == Kind.MASS)) " of ${food.name.lowercase()}" else "")
                if (l.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
                    for (x in l) Ticket(Modifier.weight(1f), 12.dp) { Text(Convert.show(x), style = MaterialTheme.typography.titleLarge) }
                    if (l.size % 2 == 1) Spacer(Modifier.weight(1f))
                } else if (food == null) {
                    Note("Cups to grams depends on what it is. Choose it:")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (f in listOf("flour", "sugar", "brown-sugar", "powdered-sugar", "butter", "rice", "oat", "honey", "milk").mapNotNull { store.book[it] }) AssistChip({ of = f.key }, { Text(f.name) })
                        AssistChip({ picking = true }, { Text("Something else") }, leadingIcon = { Icon(Ic.Search, null, Modifier.size(18.dp)) })
                    }
                } else Note("The app doesn't know what a cup of ${food.name.lowercase()} weighs.")
            }
            if (food != null) Item("For ${food.name.lowercase()}", "Tap to choose something else", Ic.Dish, onClick = { picking = true }) { Act(Ic.Close, "For any food") { of = null } }
        }

        Section("Oven")
        val h = Num.read(heat)?.first
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(heat, "Temperature", Modifier.weight(1f), number = true) { heat = it }
            Pick(listOf(true, false), fahrenheit, { if (it) "°F" else "°C" }) { fahrenheit = it }
        }
        if (h != null) Text(if (fahrenheit) "${Num.show(h)} °F is ${Math.round(Convert.celsius(h))} °C" else "${Num.show(h)} °C is ${Math.round(Convert.fahrenheit(h))} °F", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleLarge)

        Section("Good to know")
        for (l in listOf("1 gallon = 4 quarts = 8 pints = 16 cups", "1 cup = 8 fl oz = 16 tbsp = 48 tsp", "1 tbsp = 3 tsp", "1 lb = 16 oz = 454 g", "1 stick of butter = ½ cup = 8 tbsp = 4 oz")) Text(l, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
    }
    if (picking) FoodPicker("What is it?", allowNew = false, onClose = { picking = false }) { of = it.key; picking = false }
}

private fun unitFull(u: U): String = when (u) {
    U.GAL -> "gallons"; U.QUART -> "quarts"; U.PINT -> "pints"; U.CUP -> "cups"; U.FLOZ -> "fluid ounces"; U.TBSP -> "tablespoons"; U.TSP -> "teaspoons"; U.L -> "liters"; U.ML -> "milliliters"
    U.LB -> "pounds"; U.OZ -> "ounces"; U.KG -> "kilograms"; U.G -> "grams"; else -> unitName(u)
}

// ---- prompts for AI apps -------------------------------------------------------------------------

/** What to paste into an AI app so its answer opens here, and how to bring that answer back. */
@Composable
fun PromptsPage(recipe: Boolean, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    var forRecipe by rememberSaveable { mutableStateOf(recipe) }
    var link by rememberSaveable { mutableStateOf("") }
    val open = rememberFilesPicker { nav.incoming(store, it) }
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    Sheet("AI prompts", onBack) {
        Note("Text to paste into ChatGPT, Claude, Gemini or another AI app, so that what it gives back opens here.")
        Pick(listOf(false, true), forRecipe, { if (it) "A recipe" else "A list of food" }) { forRecipe = it }
        if (forRecipe) {
            StepLine(1, "Put in the link", "Or leave it empty, and attach a photo or paste the recipe in the AI app.")
            Field(link, "Link to the recipe", Modifier.padding(start = 34.dp), hint = "https://", trailing = { Act(Ic.Paste, "Paste") { clip.getText()?.text?.let { link = it.trim() } } }) { link = it }
            StepLine(2, "Copy this and send it in the AI app", null)
            PromptText(Prompts.recipe(link), "Recipe for Kitchen Confidential")
            StepLine(3, "Bring the answer back", "It makes a .cook file: save it, then open it here. Several at once is fine. If it wrote the recipe as text instead, copy that and paste it here.")
        } else {
            StepLine(1, "Copy this into the AI app", null)
            PromptText(Prompts.food, "Food list for Kitchen Confidential")
            StepLine(2, "Add what it should read, and send", "Photos or a video of your shelves, a receipt, screenshots of an order, or a list you type.")
            StepLine(3, "Bring the answer back", "It makes a .csv file: save it, then open it here. If it wrote the list as text instead, copy that and paste it here. You look everything over before it goes in.")
        }
        Row(Modifier.padding(start = 34.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet(if (forRecipe) "Open files" else "Open the file", icon = Ic.File) { open(listOf("*/*")) }
            Quiet("Paste the answer", icon = Ic.Paste) { val t = clip.getText()?.text; if (t.isNullOrBlank()) store.say("There's no text to paste") else nav.incoming(store, t) }
        }
        Spacer(Modifier.height(8.dp))
        Note("AI apps make mistakes. Look over amounts and dates before you count on them.")
    }
}

/** A numbered step of some instructions. */
@Composable
fun StepLine(n: Int, title: String, text: String?) {
    Row(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
        Text("$n", Modifier.width(34.dp), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(top = 3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A prompt, ready to copy or to send straight to another app. */
@Composable
fun PromptText(text: String, title: String) {
    val store = LocalStore.current
    val app = LocalContext.current
    var all by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Wide("Copy", Modifier.weight(1f), Ic.Copy) { Files.copy(app, text, title); store.say("Copied. Paste it into the AI app.") }
        Quiet("Send to an app", Modifier.weight(1f).height(52.dp), Ic.Share) { Files.shareText(app, text, title) }
    }
    Ticket(pad = 12.dp) {
        SelectionContainer { Text(text, maxLines = if (all) Int.MAX_VALUE else 7, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) }
        TextButton({ all = !all }, contentPadding = PaddingValues(0.dp)) { Text(if (all) "Show less" else "Show all of it") }
    }
}

// ---- how to use this app -------------------------------------------------------------------------

/** The guide, in parts that unfold (core/src/main/resources/kc/guide.md). */
@Composable
fun GuidePage(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Sheet("How to use this app", onBack) {
        for (p in Guide.parts) {
            val on = open == p.title
            Folding(p.title, on) { open = if (on) null else p.title }
            if (on) Column(Modifier.padding(start = 30.dp, bottom = 10.dp)) {
                for (b in p.blocks) Row(Modifier.padding(vertical = 4.dp)) {
                    if (b.kind != Guide.Kind.TEXT) Text(if (b.kind == Guide.Kind.STEP) "${b.number}." else "•", Modifier.width(24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                    Text(marked(b.text), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private fun marked(l: List<Pair<String, Boolean>>): AnnotatedString = buildAnnotatedString { for ((t, bold) in l) if (bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(t) } else append(t) }

// ---- after opening recipe files ------------------------------------------------------------------

/** What came in when several recipes were opened at once. */
@Composable
fun ImportedPage(ids: List<String>, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val today = store.today()
    val matcher = remember(k) { store.matcher(k) }
    val l = ids.distinct().mapNotNull { id -> cards?.firstOrNull { it.id == id } }
    Column(Modifier.fillMaxSize()) {
        Head(if (l.size == 1) "Saved a recipe" else "Saved ${l.size} recipes", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Note("They're with your other recipes now, and tagged with what you have and what's missing.", Modifier.padding(horizontal = 16.dp))
            for (c in l) RecipeRow(matcher.stand(c), k, store, today) { nav.go(Page.OneRecipe(c.id)) }
        }
    }
}

// ---- after an update -----------------------------------------------------------------------------

/** Asked once after a new version is installed: to save a copy of everything as it was before. */
@Composable
fun AfterUpdate(store: Store) {
    val news by store.updated.collectAsStateWithLifecycle()
    val save = rememberSaveBefore(store)
    val u = news ?: return
    AlertDialog(
        {}, title = { Text("Updated to ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.headlineSmall) },
        text = { Text("Your kitchen and recipes are all here. Save a backup of everything as it was in ${u.from}, before this version touched it?\n\nUntil the next update it's also under More, Backup.") },
        confirmButton = { TextButton({ save() }) { Text("Save a backup") } }, dismissButton = { TextButton({ store.updateSeen() }) { Text("Not now") } },
    )
}

/** Asks where to put the backup from before the update, and puts it there. */
@Composable
fun rememberSaveBefore(store: Store): () -> Unit {
    val l = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { to ->
        if (to != null) store.scope.launch { if (store.saveBefore(to)) { store.updateSeen(); store.say("Backup saved") } else store.say("The backup couldn't be written there") }
    }
    return { l.launch("Kitchen Confidential ${store.beforeUpdate()?.from ?: ""} backup.zip".replace("  ", " ")) }
}

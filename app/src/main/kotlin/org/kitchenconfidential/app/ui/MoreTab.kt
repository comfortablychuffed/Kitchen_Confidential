// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kitchenconfidential.app.Alerts
import org.kitchenconfidential.app.BuildConfig
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.core.*

@Composable
fun MoreTab() {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { u -> if (u != null) store.say(if (Files.write(store.app, u, Setup.write(store.kitchen.value, store.book))) "Saved the list" else "The file couldn't be written") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Head("More")
        Column(Modifier.padding(horizontal = 18.dp)) {
            Item("How to use this app", "Every part of it, in short", Ic.Help, onClick = { nav.go(Page.HowTo()) })
            Item("Weekly review", Alerts.reviewText(store, k), Ic.History, onClick = { nav.go(Page.Review()) })
            Item("Convert amounts", "Cups, spoons, gallons, grams, ounces, pounds", Ic.Scale, onClick = { nav.go(Page.Converter()) })
            Section("Filling the kitchen")
            Item("From a receipt", "A photo, or an order from Walmart or Sam's Club", Ic.Receipt, onClick = { nav.go(Page.FromReceipt()) })
            Item("AI prompts", "To have ChatGPT, Claude or Gemini make a food list or a recipe for this app", Ic.Robot, onClick = { nav.go(Page.AiPrompts()) })
            Item("Use a setup file", "Open a list that was made from a video of your shelves", Ic.File, onClick = { nav.go(Page.SetupHelp()) })
            Item("The basics", "Spices, baking, condiments, to tick off", Ic.List, onClick = { nav.go(Page.Staples()) })
            Item("Locations", k.spots.filter { !it.whole }.let { l -> if (l.isEmpty()) "Pictures of your shelves, and what's on them" else l.take(3).joinToString(", ") { it.name } + if (l.size > 3) " and ${l.size - 3} more" else "" }, Ic.Shelves, onClick = { nav.go(Page.Places()) })
            Item("Save the kitchen as a list", "A spreadsheet file, the same format", Ic.Save, onClick = { save.launch("kitchen-${Days.date(today)}.csv") })
            Section("What recipes may use")
            Item("Swaps", (if (k.mySwaps.isEmpty()) "Beef for chicken, shallots for onions" else "${k.mySwaps.size} of your own") + if (k.settings.closeOnly) ", close ones only" else "", Ic.Swap, onClick = { nav.go(Page.SwapList()) })
            Item("Avoid", avoidText(k), Ic.Block, onClick = { nav.go(Page.AvoidList()) })
            Item("Always there", k.settings.always.mapNotNull { store.book[it]?.name?.lowercase() }.joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { "Nothing" }, Ic.Pin, onClick = { nav.go(Page.Always()) })
            Section("Buying")
            Item("Keep on hand", if (k.keep.isEmpty()) "Suggested when low or out" else "${k.keep.size} ${if (k.keep.size == 1) "food" else "foods"}", Ic.Box, onClick = { nav.go(Page.KeepList()) })
            Section("The app")
            Item("Reminders", if (!k.settings.alerts || !Alerts.allowed(store.app)) "Off" else "Each day at ${clock(k.settings.alertAt)}", Ic.Bell, onClick = { nav.go(Page.AlertSettings()) })
            Item("Backup", if (k.settings.backup == null) "Only this phone's own backup so far" else if (k.settings.backedUp == 0) "On" else "Last one ${Days.near(k.settings.backedUp, today)}", Ic.Folder, onClick = { nav.go(Page.BackupSettings()) })
            Item("Where recipes come from", null, Ic.Book, onClick = { nav.go(Page.Sources()) })
            Item("Error log", "What went wrong, to send if something does", Ic.Bug, onClick = { nav.go(Page.Log()) })
            Item("About", "Version ${BuildConfig.VERSION_NAME}", Ic.Info, onClick = { nav.go(Page.About()) })
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun avoidText(k: Kitchen): String {
    val l = k.avoid.allergens.map { it.label.lowercase() } + k.avoid.foods.mapNotNull { Core.foods[it]?.name?.lowercase() } + k.avoid.words
    return if (l.isEmpty()) "Allergies and things you don't like" else l.joinToString(", ").replaceFirstChar { it.uppercase() }
}

// ---- swaps ---------------------------------------------------------------------------------------

@Composable
fun SwapsPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var food by remember { mutableStateOf<Food?>(null) }
    var picking by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf<Food?>(null) }
    var step by remember { mutableIntStateOf(0) }
    Sheet("Swaps", onBack) {
        Note("When a recipe needs something you don't have, these say what else would do. Swaps are only offered when the stand-in is in the kitchen.")
        Toggle("Only close swaps", k.settings.closeOnly, "Shallots for onions, but not beef for chicken") { on -> store.act { it.copy(settings = it.settings.copy(closeOnly = on)) } }
        Section("Your own") { TextButton({ step = 1 }) { Text("Add one") } }
        if (k.mySwaps.isEmpty()) Note("None yet.")
        for (s in k.mySwaps) Item("${store.book[s.food]?.name ?: s.food} → ${store.book[s.with]?.name?.lowercase() ?: s.with}", if (s.bothWays) "Both ways" else "One way: use ${store.book[s.with]?.name?.lowercase()} for ${store.book[s.food]?.name?.lowercase()}", onClick = { store.act { x -> x.copy(mySwaps = x.mySwaps.map { if (it == s) it.copy(bothWays = !it.bothWays) else it }) } }) {
            Act(Ic.Close, "Delete") { store.act("Deleted") { x -> x.copy(mySwaps = x.mySwaps - s) } }
        }
        Section("Look one up")
        Item(food?.name ?: "Choose a food", if (food == null) "See what can stand in for it, and switch off what you don't want" else "Tap to choose another", Ic.Search, onClick = { picking = true })
        food?.let { f ->
            val all = store.swaps.all(f.key)
            if (all.isEmpty()) Note("Nothing stands in for ${f.name.lowercase()}. Add your own above.")
            for (s in all) {
                val on = s.id !in k.swapsOff
                Toggle(
                    s.parts.joinToString(" + ") { p -> (if (p.ratio != 1.0) "${Num.show(p.ratio)}× " else "") + (store.book[p.food]?.name?.lowercase() ?: p.food) }.replaceFirstChar { it.uppercase() }, on,
                    listOfNotNull(if (s.mine) "Yours" else if (s.level == Closeness.CLOSE) "Close" else "Works, tastes different", s.note.ifEmpty { null }).joinToString(". "),
                ) { store.act { x -> x.copy(swapsOff = if (on) x.swapsOff + s.id else x.swapsOff - s.id) } }
            }
        }
    }
    if (picking) FoodPicker("What stands in for…", onClose = { picking = false }) { food = it; picking = false }
    if (step == 1) FoodPicker("When a recipe needs", onClose = { step = 0 }) { from = it; step = 2 }
    if (step == 2) FoodPicker("use this instead of ${from?.name?.lowercase()}", onClose = { step = 0 }) { w ->
        val f = from
        if (f != null && f.key != w.key) store.act("${f.name} and ${w.name.lowercase()} swap now") { x -> x.copy(mySwaps = x.mySwaps.filter { it.food != f.key || it.with != w.key } + MySwap(f.key, w.key)) }
        step = 0
    }
}

// ---- avoid ---------------------------------------------------------------------------------------

@Composable
fun AvoidPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    var word by rememberSaveable { mutableStateOf("") }
    fun set(change: (Avoid) -> Avoid) = store.act { it.copy(avoid = change(it.avoid)) }
    Sheet("Avoid", onBack) {
        Ticket(Modifier.padding(vertical = 8.dp)) {
            Text("This is a filter, not a safety check", style = MaterialTheme.typography.titleMedium)
            Text("It goes by the names of ingredients. It can't see what's inside a product or what it was made near. With an allergy, read the package every time.", style = MaterialTheme.typography.bodyMedium)
        }
        Note("Recipes with these are left out, and they're never offered as a swap.")
        for (a in Allergen.entries) Toggle(a.label, a in k.avoid.allergens) { on -> set { it.copy(allergens = if (on) it.allergens + a else it.allergens - a) } }
        Section("Foods") { TextButton({ picking = true }) { Text("Add") } }
        if (k.avoid.foods.isEmpty()) Note("None.")
        for (f in k.avoid.foods) Item(store.book[f]?.name ?: f) { Act(Ic.Close, "Take it off") { set { it.copy(foods = it.foods - f) } } }
        Section("Words")
        Note("Anything with this word in an ingredient or a recipe's name.")
        for (w in k.avoid.words) Item(w) { Act(Ic.Close, "Take it off") { set { it.copy(words = it.words - w) } } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(word, "A word", Modifier.weight(1f)) { word = it }
            TextButton({ set { it.copy(words = it.words + word.trim()) }; word = "" }, enabled = word.isNotBlank()) { Text("Add") }
        }
    }
    if (picking) FoodPicker("Avoid", onClose = { picking = false }) { f -> set { it.copy(foods = it.foods + f.key) }; picking = false }
}

// ---- lists of foods ------------------------------------------------------------------------------

@Composable
fun AlwaysPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    FoodList("Always there", "Recipes never count these as missing, and nothing is taken out for them. Good for what you never run out of.", k.settings.always, onBack) { store.act { x -> x.copy(settings = x.settings.copy(always = it)) } }
}

@Composable
fun KeepPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    FoodList("Keep on hand", "These are suggested on the Groceries tab when they run low or out. Things you buy often are suggested by themselves.", k.keep, onBack) { store.act { x -> x.copy(keep = it) } }
}

@Composable
private fun FoodList(title: String, note: String, foods: Set<String>, onBack: () -> Unit, onChange: (Set<String>) -> Unit) {
    val store = LocalStore.current
    var picking by remember { mutableStateOf(false) }
    Sheet(title, onBack, bottom = { Wide("Add a food", icon = Ic.Add) { picking = true } }) {
        Note(note)
        for (f in foods.sortedBy { store.book[it]?.name }) Item(store.book[f]?.name ?: f) { Act(Ic.Close, "Take it off") { onChange(foods - f) } }
    }
    if (picking) FoodPicker(title, onClose = { picking = false }) { onChange(foods + it.key); picking = false }
}

// ---- reminders -----------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(Alerts.allowed(app)) }
    var time by remember { mutableIntStateOf(0) }
    fun set(change: (Settings) -> Settings) = store.act { it.copy(settings = change(it.settings)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        // Android asks at most twice; after that it's in the phone's settings.
        if (!ok) app.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, app.packageName))
    }
    Sheet("Reminders", onBack) {
        val on = k.settings.alerts && allowed
        Toggle("Reminders", on, "One a day, only when there's something to say, and the weekly review") { want ->
            set { it.copy(alerts = want) }
            if (want && !Alerts.allowed(app)) { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else app.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, app.packageName)) } else allowed = Alerts.allowed(app)
        }
        Item("Time of day", clock(k.settings.alertAt), onClick = { time = 1 })
        Text("Say \"use soon\" this many days ahead", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
        Pick(listOf(1, 2, 3, 5, 7), k.settings.soonDays, { "$it" }) { n -> set { it.copy(soonDays = n) } }
        Section("Weekly review")
        Pick(DayOfWeek.entries, DayOfWeek.of(k.settings.reviewDay), { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }) { d -> set { it.copy(reviewDay = d.value) } }
        Item("Time", clock(k.settings.reviewAt), onClick = { time = 2 })
        if (on) TextButton({ Alerts.daily(store, again = true); if (store.actions().summary(store.kitchen.value) == null) store.say("There's nothing to say today, so there'd be no reminder") }) { Text("Show today's now") }
    }
    if (time > 0) {
        val at = if (time == 1) k.settings.alertAt else k.settings.reviewAt
        val s = rememberTimePickerState(at / 60, at % 60, is24Hour = false)
        AlertDialog({ time = 0 }, confirmButton = { TextButton({ val m = s.hour * 60 + s.minute; if (time == 1) set { it.copy(alertAt = m) } else set { it.copy(reviewAt = m) }; time = 0 }) { Text("Set") } }, dismissButton = { TextButton({ time = 0 }) { Text("Cancel") } }, text = { TimeInput(s) })
    }
}

// ---- backup --------------------------------------------------------------------------------------

@Composable
fun BackupPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    var found by remember { mutableStateOf<Backup.Contents?>(null) }
    fun keep(u: Uri) = try { store.app.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (e: SecurityException) { Logs.error("keeping access to the backup file", e) }
    val make = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) { keep(u); store.backUpTo(u) } }
    val open = rememberFilePicker { u -> found = store.readBackup(u); if (found == null) store.say("That isn't a backup from this app") }
    LaunchedEffect(nav.pending) { nav.pending?.let { u -> nav.pending = null; found = store.readBackup(u); if (found == null) store.say("That isn't a backup from this app") } }
    Sheet("Backup", onBack) {
        Note("A backup has your kitchen, lists, prices, photos, and the recipes that are yours or marked.")
        Section("A file you choose")
        if (k.settings.backup == null) {
            Note("Pick a place off this phone, like Google Drive. The file is written over with the newest each time you leave the app.")
            Wide("Choose where", icon = Ic.Folder) { make.launch("Kitchen Confidential backup.zip") }
        } else {
            Item("On", if (k.settings.backedUp == 0) "Written when you leave the app" else "Last written ${Days.near(k.settings.backedUp, today)}", Ic.DoneFull)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Quiet("Another place") { make.launch("Kitchen Confidential backup.zip") }
                Quiet("Stop") { store.act { it.copy(settings = it.settings.copy(backup = null, backedUp = 0)) } }
            }
        }
        Section("The phone's own backup")
        Note("If Google backup is on in the phone's settings, Android keeps a copy too, about once a day. It comes back when you set up a new phone or install the app again.")
        val before = remember { store.beforeUpdate() }
        val saveBefore = rememberSaveBefore(store)
        if (before != null) {
            Section("From before the last update")
            Note("Everything as it was in version ${before.from}. The app keeps it until the next update.")
            Quiet("Save it", icon = Ic.Save) { saveBefore() }
        }
        Section("Restore")
        Quiet("Open a backup", icon = Ic.History) { open("application/zip") }
    }
    found?.let { c ->
        Confirm("Replace what's here?", "The backup has ${c.kitchen.packs.size} items in the kitchen, ${c.recipes.size} recipes and ${c.kitchen.groceries.count { !it.done }} on the grocery list. This phone has ${k.packs.size} items; they'd be replaced. Recipes are added to the ones here.", "Restore", danger = k.packs.isNotEmpty(), onClose = { found = null }) {
            store.restore(c)
            nav.home(Tab.KITCHEN)
        }
    }
}

// ---- recipe sources ------------------------------------------------------------------------------

@Composable
fun SourcesPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val cards by store.recipes.cards.collectAsStateWithLifecycle()
    val busy by store.recipes.busy.collectAsStateWithLifecycle()
    val by = cards.orEmpty().groupingBy { it.source }.eachCount()
    val meals = by["mealdb"] ?: 0
    Sheet("Where recipes come from", onBack) {
        Section("On the phone")
        Item("Comes with the app", "${(by["tabular"] ?: 0) + (by["lorenz"] ?: 0) + (by["public"] ?: 0)} recipes")
        Item("Yours and saved", cards.orEmpty().count { Recipes.own(it) }.let { if (it == 1) "1 recipe" else "$it recipes" })
        Item("TheMealDB", if (busy != null) busy else if (meals == 0) "Several hundred dishes from around the world, with photos. A one-time download." else "$meals recipes")
        if (busy == null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet(if (meals == 0) "Get them" else "Update") { store.recipes.getMealDb() }
            if (meals > 0) Quiet("Remove") { store.recipes.removeMealDb() }
        }
        Section("Online")
        Item("The Cooklang index", "recipes.cooklang.org: recipes people publish as Cooklang files", onClick = { nav.go(Page.Online()) })
        Item("Recipe sites", "Budget Bytes, RecipeTin Eats, Skinnytaste, and any page you share to the app. The app only keeps the recipes you save.", onClick = { nav.go(Page.Online()) })
        Section("Barcodes")
        Toggle("Look up online", k.settings.online, "When a barcode isn't on the phone's own list, ask Open Food Facts") { on -> store.act { it.copy(settings = it.settings.copy(online = on)) } }
        if (k.hidden.isNotEmpty()) {
            Section("Hidden recipes", count = k.hidden.size)
            for (c in cards.orEmpty().filter { it.id in k.hidden }) Item(c.title) { TextButton({ store.act { it.copy(hidden = it.hidden - c.id) } }) { Text("Show") } }
        }
        TextButton({ Files.openPage(app, "https://cooklang.org") }, contentPadding = PaddingValues(0.dp)) { Text("What a Cooklang file is") }
    }
}

// ---- the log -------------------------------------------------------------------------------------

@Composable
fun LogPage(onBack: () -> Unit) {
    val app = LocalContext.current
    var lines by remember { mutableStateOf(Logs.all().asReversed()) }
    val time = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.US) }
    Column(Modifier.fillMaxSize()) {
        Head("Error log", onBack) {
            Act(Ic.Share, "Send the log", enabled = lines.isNotEmpty()) { Files.shareFile(app, "kitchen-confidential-log.txt", lines.asReversed().joinToString("\n") { "${time.format(Date(it.time))}  ${it.kind}  ${it.text}" }) }
            Act(Ic.Delete, "Clear the log", enabled = lines.isNotEmpty()) { Logs.clear(); lines = emptyList() }
        }
        Note("Also lists barcodes that weren't found and recipe pages that couldn't be read. Nothing leaves the phone unless you send it.", Modifier.padding(horizontal = 16.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            items(lines.size) { i ->
                val l = lines[i]
                Column(Modifier.padding(vertical = 5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tag(l.kind, if (l.kind in setOf("error", "crash", "stopped")) Tone.BAD else Tone.PLAIN)
                        Text(time.format(Date(l.time)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(l.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
            item { Spacer(Modifier.navigationBarsPadding()) }
        }
    }
}

// ---- about ---------------------------------------------------------------------------------------

@Composable
fun AboutPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val app = LocalContext.current
    var license by remember { mutableStateOf<String?>(null) }
    val list by produceState<ProductList?>(null) { value = withContext(Dispatchers.IO) { store.lookup.list } }
    fun page(u: String): () -> Unit = { Files.openPage(app, u) }
    Sheet("About", onBack) {
        Text("Kitchen Confidential ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
        Note("Free software under the GNU GPL, version 3. No ads, no account, no tracking: the kitchen stays on this phone and in the backups you choose.")
        Item("Source code", "github.com/comfortablychuffed/Kitchen_Confidential", onClick = page("https://github.com/comfortablychuffed/Kitchen_Confidential"))
        Section("Where things come from")
        Item("Products by barcode", "USDA FoodData Central, Branded Foods" + (list?.let { ", ${it.date}: ${"%,d".format(Locale.US, it.count)} products" } ?: "") + ". Public domain.", onClick = page("https://fdc.nal.usda.gov"))
        Item("Other barcodes", "Open Food Facts, by its contributors, under the Open Database License", onClick = page("https://world.openfoodfacts.org"))
        Item("How long food keeps", "Meat, fish, eggs and leftovers: the USDA and FDA cold storage chart at FoodSafety.gov. The rest are typical times.", onClick = page("https://www.foodsafety.gov/food-safety-charts/cold-food-storage-charts"))
        Item("Starter recipes", "John Chen's Tabular Recipes and James Lorenz's Recipes (MIT), Public Domain Recipes (public domain)", onClick = { license = "recipes-MIT.txt" })
        Item("TheMealDB", "themealdb.com, free for personal use", onClick = page("https://www.themealdb.com"))
        Item("The Cooklang index", "recipes.cooklang.org. Each recipe belongs to whoever published it.", onClick = page("https://recipes.cooklang.org"))
        Section("Made with")
        Item("Jetpack Compose, CameraX, Kotlin, ZXing", "Apache License 2.0", onClick = { license = "Apache-2.0.txt" })
        Item("ZXing-C++", "Reads the barcodes. Apache License 2.0", onClick = { license = "Apache-2.0.txt" })
        Item("ML Kit by Google", "Reads photos of recipes and receipts, on the phone", onClick = page("https://developers.google.com/ml-kit/terms"))
        Item("Material Symbols", "The icons, by Google. Apache License 2.0", onClick = { license = "Apache-2.0.txt" })
        Item("Barlow Condensed", "The headings, by Jeremy Tribby. SIL Open Font License", onClick = { license = "barlow-condensed-OFL.txt" })
    }
    license?.let { f ->
        val text = remember(f) { try { app.assets.open("licenses/$f").bufferedReader().use { it.readText() } } catch (e: Exception) { "Missing: $f" } }
        Full({ license = null }) { Sheet(f.substringBeforeLast('.'), { license = null }) { Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)) } }
    }
}

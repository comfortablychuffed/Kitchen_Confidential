// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** What's asked about a new package: the quick menu after a scan, and adding by hand. */
@Stable
class PackForm(private val store: Store, name: String, food: Food?, size: Amt? = null, place: Place? = null, val barcode: String? = null, price: Double? = null) {
    var name by mutableStateOf(name)
    var food by mutableStateOf(food)
    val size = AmountText(size ?: food?.pack)
    var count by mutableIntStateOf(1)
    var place by mutableStateOf(place ?: food?.place ?: Place.PANTRY)
    private var placed = place != null
    private var chosen = food != null
    /** The list of foods is open, to say what it counts as. */
    var asking by mutableStateOf(false)
    var date by mutableStateOf("")
    var price by mutableStateOf(price?.let { "%.2f".format(java.util.Locale.US, it) } ?: "")
    var shop by mutableStateOf(store.kitchen.value.settings.store ?: "")
    var left by mutableDoubleStateOf(1.0)
    var note by mutableStateOf("")
    var photo by mutableStateOf<String?>(null)

    val expires: Int? get() = if (date.isBlank()) null else Days.parse(date, store.today())
    val ready: Boolean get() = food != null && size.amt != null && (date.isBlank() || expires != null)
    val guess: Int? get() = store.actions().guess(food, place, left < 0.95)

    /** While nobody has said what it counts as, the name being typed does: "Elk sausage" is a sausage. */
    fun type(t: String) {
        name = t
        if (!chosen) { val f = store.book.product(t); if (f == null) food = null else fill(f) }
    }

    fun take(f: Food) { chosen = true; fill(f) }

    private fun fill(f: Food) {
        food = f
        if (size.n.isBlank()) size.set(f.pack ?: Amt(1.0, U.EACH))
        if (!placed) place = f.place
        if (name.isBlank()) name = f.name
    }

    fun put(p: Place) { place = p; placed = true }

    fun pack(): NewPack? {
        val f = food ?: return null
        return NewPack(f.key, name.trim().ifEmpty { f.name }, size.amt ?: return null, count, place, expires, price.replace("$", "").trim().toDoubleOrNull(), shop.trim().ifEmpty { null }, barcode, left, note = note.trim(), photo = photo)
    }
}

@Composable
fun PackFields(form: PackForm, everything: Boolean = false) {
    val store = LocalStore.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var more by remember { mutableStateOf(everything) }
    val f = form.food

    Field(form.name, "Name") { form.type(it) }
    Item(
        if (f == null) "What does it count as?" else "Counts as ${f.name.lowercase()}",
        if (f == null) "The plain food a recipe would call it" else if (f.allergens.isNotEmpty() && k.avoid.food(f, form.name, store.book)) "On your avoid list" else "How recipes will find it",
        if (f == null) Ic.Warn else Ic.Dish, onClick = { form.asking = true },
    )
    Amount(form.size, "Size of one")
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("How many", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Stepper(form.count) { form.count = it }
    }
    Pick(Place.entries, form.place, { it.label }) { form.put(it) }
    DateBox(form.date, store.today(), form.guess) { form.date = it }
    if (!more) TextButton({ more = true }, contentPadding = PaddingValues(0.dp)) { Text("Price, photo, already open…") } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(form.price, "Price", Modifier.weight(1f), hint = "3.99", number = true) { form.price = it }
            Field(form.shop, "Store", Modifier.weight(1.4f)) { form.shop = it }
        }
        Text("How full", Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.bodyLarge)
        Pick(listOf(1.0 to "Full", 0.75 to "¾", 0.5 to "½", 0.25 to "¼"), listOf(1.0 to "Full", 0.75 to "¾", 0.5 to "½", 0.25 to "¼").firstOrNull { it.first == form.left }, { it.second }) { form.left = it.first }
        PhotoRow(form.photo) { form.photo = it }
        Field(form.note, "Note") { form.note = it }
    }
    if (form.asking) FoodPicker("Counts as", start = if (f == null) form.name else "", note = "Asked once: the app remembers it for this product.", onClose = { form.asking = false }) { form.take(it); form.asking = false }
}

@Composable
fun PhotoRow(photo: String?, onChange: (String?) -> Unit) {
    val store = LocalStore.current
    val shoot = rememberCamera { onChange(it.name) }
    val choose = rememberGallery { onChange(it.name) }
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (photo != null) Picture(File(store.photos, photo).path, Modifier.size(56.dp).clipCard(), 200)
        Quiet(if (photo == null) "Take a photo" else "Retake", icon = Ic.Camera, onClick = shoot)
        if (photo == null) Quiet("Choose", icon = Ic.Photo, onClick = choose) else TextButton({ onChange(null) }) { Text("Remove") }
    }
}

/** Adding something by hand: first what it is, then the same questions as after a scan. */
@Composable
fun AddPage(name: String, food: Food?, onBack: () -> Unit) {
    val store = LocalStore.current
    var form by remember { mutableStateOf(if (food != null || name.isNotEmpty()) PackForm(store, name.ifEmpty { food?.name.orEmpty() }, food ?: store.book.product(name)) else null) }
    val f = form
    if (f == null) {
        AddFind(onBack) { n, x -> form = PackForm(store, n, x) }
        return
    }
    Sheet("Add", onBack, bottom = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet("Add, then another", Modifier.weight(1f).height(52.dp), enabled = f.ready) { f.pack()?.let { p -> store.act("Added ${p.label}") { add(it, p) } }; form = null }
            Wide("Add", Modifier.weight(1f), enabled = f.ready) { f.pack()?.let { p -> store.act("Added ${p.label}") { add(it, p) } }; onBack() }
        }
    }) { PackFields(f, everything = true) }
}

@Composable
private fun AddFind(onBack: () -> Unit, onPick: (String, Food?) -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    var q by remember { mutableStateOf("") }
    val found = remember(q) { if (q.isBlank()) emptyList() else store.book.search(q, 30) }
    val k by store.kitchen.collectAsStateWithLifecycle()
    // What's bought most, one tap away.
    val often = remember { k.events.filter { it.what == What.BUY }.groupingBy { it.food }.eachCount().entries.sortedByDescending { it.value }.mapNotNull { store.book[it.key] }.take(20) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Head("Add by hand", onBack)
        Find(q, "What is it?", Modifier.padding(horizontal = 16.dp), ready = true, onDone = { if (q.isNotBlank()) onPick(Names.title(q), store.book.product(q)) }) { q = it }
        if (q.isBlank()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Several things at once, or something that isn't a product.
            AssistChip({ nav.swap(Page.FromReceipt()) }, { Text("From a receipt") }, leadingIcon = { Icon(Ic.Receipt, null, Modifier.size(18.dp)) })
            AssistChip({ nav.swap(Page.Leftovers()) }, { Text("Leftovers") }, leadingIcon = { Icon(Ic.Pan, null, Modifier.size(18.dp)) })
            AssistChip({ nav.swap(Page.Staples()) }, { Text("The basics") }, leadingIcon = { Icon(Ic.List, null, Modifier.size(18.dp)) })
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            // What was typed comes first, unless it's exactly one of the foods below.
            if (q.isNotBlank() && found.none { it.name.equals(q.trim(), true) }) item { Item("\"${Names.title(q)}\"", store.book.product(q)?.let { "Counts as ${it.name.lowercase()}" } ?: "You'll be asked what it counts as", Ic.Add, onClick = { onPick(Names.title(q), store.book.product(q)) }) }
            if (q.isBlank() && often.isNotEmpty()) item { Section("Bought often") }
            val l = if (q.isBlank()) often.ifEmpty { store.book.all.filter { it.common }.sortedBy { it.name } } else found
            items(l.size) { i -> Item(l[i].name, l[i].category.label, onClick = { onPick(l[i].name, l[i]) }) {} }
            item { Spacer(Modifier.navigationBarsPadding()) }
        }
    }
}

/** Everything about one package, to correct. */
@Composable
fun EditPage(id: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val start = remember { store.kitchen.value.packs.firstOrNull { it.id == id } }
    if (start == null) { LaunchedEffect(Unit) { onBack() }; return }
    val today = store.today()
    var name by remember { mutableStateOf(start.label) }
    var food by remember { mutableStateOf(store.book[start.food]) }
    val size = remember { AmountText(start.size) }
    val left = remember { AmountText(start.amt) }
    var place by remember { mutableStateOf(start.place) }
    var date by remember { mutableStateOf(start.expires?.let { typed(Days.date(it)) } ?: "") }
    var price by remember { mutableStateOf(start.price?.let { "%.2f".format(java.util.Locale.US, it) } ?: "") }
    var shop by remember { mutableStateOf(start.store ?: "") }
    var note by remember { mutableStateOf(start.note) }
    var photo by remember { mutableStateOf(start.photo) }
    var made by remember { mutableStateOf(start.made.joinToString(", ")) }
    var picking by remember { mutableStateOf(false) }
    val day = if (date.isBlank()) null else Days.parse(date, today)
    // The amount left follows the size when its unit is changed.
    val s = size.amt
    val l = left.amt?.let { a -> if (s == null || a.u == s.u) a else (food?.convert(a, s.u, s) ?: a.copy(u = s.u)) } ?: if (left.n.trim() == "0") Amt(0.0, size.u) else null
    Sheet("Edit", onBack, bottom = {
        Wide("Save", enabled = s != null && l != null && (date.isBlank() || day != null) && (food != null || start.meal)) {
            store.act { k ->
                val p = start.copy(
                    label = name.trim().ifEmpty { start.label }, food = food?.key ?: start.food, size = s!!, amt = Amt(l!!.n, s.u), place = place, expires = day, guessed = start.guessed && day == start.expires,
                    price = price.replace("$", "").trim().toDoubleOrNull(), store = shop.trim().ifEmpty { null }, note = note.trim(), photo = photo, check = false,
                    spot = start.spot.takeIf { place == start.place }, made = made.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                )
                val learned = p.barcode?.let { b -> k.learned + (b to Learned(p.label, p.food, p.size, p.place)) } ?: k.learned
                // A price typed in later belongs to the day it was bought.
                val i = k.events.indexOfLast { it.what == What.BUY && it.food == start.food && it.day == start.added }
                val events = if (i < 0) k.events else k.events.toMutableList().also { e -> e[i] = e[i].copy(food = p.food, price = p.price, store = p.store, size = p.size, label = p.label) }
                if (p.amt.n <= 0) usedUp(edit(k.copy(learned = learned, events = events), p.copy(amt = p.size)), p.id) else edit(k.copy(learned = learned, events = events), p)
            }
            onBack()
        }
    }) {
        Field(name, "Name") { name = it }
        if (!start.meal) Item(food?.let { "Counts as ${it.name.lowercase()}" } ?: "What does it count as?", "How recipes will find it", Ic.Dish, onClick = { picking = true })
        Amount(size, "Size when full")
        Amount(left, "Left now")
        Text("Where", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyLarge)
        Pick(Place.entries, place, { it.label }) { place = it }
        DateBox(date, today, null) { date = it }
        if (!start.meal) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(price, "Price", Modifier.weight(1f), hint = "3.99", number = true) { price = it }
            Field(shop, "Store", Modifier.weight(1.4f)) { shop = it }
        }
        PhotoRow(photo) { photo = it }
        if (start.meal) Field(made, "Made with", hint = "beef, carrots, onion") { made = it }
        Field(note, "Note") { note = it }
        if (start.barcode != null) Note("Barcode ${start.barcode}")
    }
    if (picking) FoodPicker("Counts as", onClose = { picking = false }) { food = it; picking = false }
}

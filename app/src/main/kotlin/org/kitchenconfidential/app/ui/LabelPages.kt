// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.LabelArt
import org.kitchenconfidential.app.LabelSize
import org.kitchenconfidential.core.*

/** Labels for these packages, to print some other way: as pictures, or on a page at their real size. */
@Composable
fun LabelsPage(ids: List<String>, onBack: () -> Unit) {
    val store = LocalStore.current
    val app = LocalContext.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    val size = store.look.labelSize
    val packs = ids.mapNotNull { id -> k.packs.firstOrNull { it.id == id } }
    val words = packs.map { Label.of(it, store.actions().name(it)) }
    val art by produceState<List<Bitmap>?>(null, words, size) { value = withContext(Dispatchers.Default) { words.map { LabelArt.draw(app, it, size) } } }
    val name = Backup.fileName(words.firstOrNull()?.name ?: "Label")
    fun pictures(l: List<Bitmap>) = l.mapIndexed { i, b -> (if (l.size == 1) "$name label.png" else "$name label ${i + 1}.png") to LabelArt.png(b) }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { u -> val l = art; if (u != null && l != null) store.say(if (Files.write(app, u, LabelArt.pdf(l, size))) "Saved the page" else "The file couldn't be written") }

    Sheet(if (packs.size == 1) "Label" else "${packs.size} labels", onBack) {
        if (packs.isEmpty()) { Note("What this label was for isn't in the kitchen any more."); return@Sheet }
        Pick(LabelSize.entries, size, { it.label }) { store.look.labelSize = it }
        val l = art
        for ((i, p) in packs.withIndex()) {
            val b = l?.getOrNull(i)
            Box(Modifier.padding(vertical = 8.dp).fillMaxWidth(if (size == LabelSize.SMALL) 0.8f else 1f).aspectRatio((size.wide / size.high).toFloat()).clipCard().background(androidx.compose.ui.graphics.Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                if (b != null) Image(remember(b) { b.asImageBitmap() }, "Label: ${words[i].name}, ${p.amt.show()}${p.expires?.let { ", use by ${Days.show(it, today)}" } ?: ""}", Modifier.matchParentSize())
            }
        }
        Note("Scan the code with this app, on the Kitchen tab, to find the container again or to add it to another kitchen. Any phone's camera shows what it says.")
        if (l == null) return@Sheet
        Section(if (l.size == 1) "As a picture" else "As pictures")
        Note("For a label printer's own app, or to print like a photo.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet("Send", icon = Ic.Share) { Files.shareFiles(app, pictures(l), "image/png") }
            if (LabelArt.canSave) Quiet("Save to Photos", icon = Ic.Save) { store.say(if (LabelArt.toPhotos(app, pictures(l))) "Saved to your photos" else "That couldn't be saved") }
        }
        Section("On a page")
        Note("A PDF in letter size for an ordinary printer. The labels are at their real size, with lines to cut along. Print it at 100%, not \"fit to page\".")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet("Send", icon = Ic.Share) { Files.shareFiles(app, listOf("$name label.pdf" to LabelArt.pdf(l, size)), "application/pdf") }
            Quiet("Save", icon = Ic.Save) { savePdf.launch("$name label.pdf") }
        }
    }
}

/** A label for something that isn't in this kitchen: from someone else's, or used up since. */
@Composable
fun FoundLabelPage(label: Label, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val today = store.today()
    // A food this phone doesn't know goes by its name.
    val pack = remember(label) { label.pack(today).let { p -> if (p.meal || store.book[p.food] != null) p else store.book.product(p.label)?.let { f -> p.copy(food = f.key) } ?: p.copy(food = "meal:" + Names.key(p.label), meal = true) } }
    Sheet("Label", onBack, bottom = {
        Wide("Add it to the kitchen", icon = Ic.Add) {
            nav.back()
            store.act("Added ${label.name}") { k -> k.copy(packs = k.packs.filter { it.id != pack.id } + pack) }
            nav.show(pack)
        }
    }) {
        Text(label.name, style = MaterialTheme.typography.headlineMedium)
        val facts = listOfNotNull(
            label.made?.let { (if (label.meal) "Made " else "Packed ") + dayText(it, today) }, label.useBy?.let { (if (it < today) "Was good until " else "Good until ") + dayText(it, today) },
            label.amt?.show()?.ifEmpty { null }?.let { "$it, when the label was made" }, if (label.frozen) "In the freezer" else null,
        )
        for (f in facts) Text(f, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyLarge)
        if (label.with.isNotEmpty()) {
            Section(if (label.meal) "Made with" else "What it is")
            Text(label.with.joinToString(", "), style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(10.dp))
        Note("It isn't in this kitchen: it was used up, or the label is from someone else's.")
    }
}

/** A finished meal that didn't come out of a recipe here: take-out, or what was cooked by heart. */
@Composable
fun LeftoversPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    var name by rememberSaveable { mutableStateOf("") }
    var made by rememberSaveable { mutableStateOf("") }
    var n by rememberSaveable { mutableIntStateOf(2) }
    var boxes by rememberSaveable { mutableIntStateOf(1) }
    var where by rememberSaveable { mutableStateOf(Place.FRIDGE) }
    Sheet("Leftovers", onBack, bottom = {
        Wide("Add", enabled = name.isNotBlank()) {
            val had = store.kitchen.value.packs.map { it.id }.toSet()
            store.act("Added ${name.trim()}") { leftovers(it, Names.title(name), n.toDouble(), null, where, boxes, made.split(',', '\n').map { x -> x.trim() }.filter { x -> x.isNotEmpty() }) }
            val new = store.kitchen.value.packs.map { it.id }.filter { it !in had }
            onBack()
            if (store.look.label) nav.go(Page.Labels(new))
        }
    }) {
        Field(name, "What is it?", hint = "Pot roast") { name = it }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Text("Servings", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Stepper(n, range = 1..40) { n = it; boxes = boxes.coerceAtMost(it) } }
        if (n > 1) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) { Text("Containers", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Stepper(boxes, range = 1..n) { boxes = it } }
        Pick(listOf(Place.FRIDGE, Place.FREEZER), where, { it.label }, Modifier.padding(top = 8.dp)) { where = it }
        Note(if (where == Place.FREEZER) "Best within 3 months." else "Good for ${Actions.LEFTOVER_DAYS} days.")
        Field(made, "What's in it, if you like", hint = "beef, carrots, onion") { made = it }
        Toggle("Make a label to print", store.look.label, "With a QR code this app scans later") { store.look.label = it }
    }
}

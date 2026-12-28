// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.app.Recipes
import org.kitchenconfidential.core.*

/** A recipe of one's own: typed, pasted, or read from a photo. Also edits one that's saved. */
@Composable
fun WritePage(id: String?, text: String, picture: Uri?, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    var title by remember { mutableStateOf("") }
    var ings by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var serves by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("") }
    var meal by remember { mutableStateOf<Meal?>(null) }
    var url by remember { mutableStateOf<String?>(null) }
    /** What else came with it, and isn't in the boxes: its picture, author and tags. */
    var rest by remember { mutableStateOf<Draft?>(null) }
    var reading by remember { mutableStateOf(false) }

    fun fill(d: Draft) {
        if (title.isBlank()) title = d.title
        ings = (ings.trim() + "\n" + d.ingredients.joinToString("\n")).trim()
        steps = (steps.trim() + "\n" + d.steps.joinToString("\n")).trim()
        if (serves.isBlank()) serves = d.servings?.let { Num.show(it) } ?: ""
        if (minutes.isBlank()) minutes = d.minutes?.toString() ?: ""
        if (url == null) url = d.url
        if (rest == null) rest = d
    }

    /** Pasted or shared text: a recipe file ("@onion{1}"), or just words. */
    fun take(t: String) {
        fill(Draft.read(t))
        if (meal == null) meal = Cook.files(t).firstOrNull()?.let { Cook.parse(it).meal }
    }

    LaunchedEffect(Unit) {
        if (text.isNotBlank()) take(text)
        if (id != null) store.recipes.text(id)?.let { t ->
            fill(Draft.of(Cook.parse(t)))
            meal = store.recipes.cards.value?.firstOrNull { it.id == id }?.meal
        }
    }

    fun read(f: File) {
        reading = true
        val done: (String) -> Unit = { t ->
            reading = false
            if (t.isBlank()) store.say("No text could be read in that photo") else take(t)
            f.delete()
        }
        try {
            val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            reader.process(InputImage.fromFilePath(app, Uri.fromFile(f)))
                .addOnSuccessListener { r -> done(r.textBlocks.joinToString("\n") { it.text }) }
                .addOnFailureListener { e -> Logs.error("reading a photo", e); done("") }
                .addOnCompleteListener { reader.close() }
        } catch (e: Exception) {
            Logs.error("reading a photo", e)
            done("")
        }
    }
    LaunchedEffect(Unit) { if (picture != null) Files.keep(store, picture)?.let { read(it) } ?: store.say("That picture couldn't be opened") }
    val shoot = rememberCamera { read(it) }
    val choose = rememberGallery { read(it) }
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    Sheet(if (id == null) "New recipe" else "Edit recipe", onBack, bottom = {
        Wide("Save", enabled = title.isNotBlank() && ings.isNotBlank()) {
            val lines = ings.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val d = Draft(title.trim(), lines, steps.lines().map { it.trim().replace(Regex("^\\d+[.)]\\s+"), "") }.filter { it.isNotEmpty() }, Num.read(serves)?.first, minutes.trim().toIntOrNull() ?: Cook.minutes(minutes), url, rest?.image, rest?.author, rest?.tags.orEmpty(), rest?.extra.orEmpty())
            store.scope.launch {
                val own = id != null && store.recipes.cards.value?.firstOrNull { it.id == id }?.let { Recipes.own(it) } == true
                val to = if (own) id!! else "my:" + UUID.randomUUID().toString().take(8)
                val src = if (own) store.recipes.cards.value!!.first { it.id == id }.source else "mine"
                val c = store.recipes.save(to, src, d.cook(meal), meal)
                store.say("Saved: ${c.title}")
                onBack()
                if (!own) { if (id != null) nav.back(); nav.go(Page.OneRecipe(c.id)) }
            }
        }
    }) {
        if (id == null) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Quiet("Paste", icon = Ic.Paste) { val c = clip.getText()?.text; if (c.isNullOrBlank()) store.say("There's no text to paste") else take(c) }
                Quiet("Photograph a page", icon = Ic.Camera, onClick = shoot)
                Quiet("From a picture", icon = Ic.Photo, onClick = choose)
            }
            if (reading) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Reading the photo…") }
            else Note("Paste a whole recipe, or what an AI app made of one, and it's sorted into the boxes below. More than one photo is fine: each adds to what's there.")
        }
        Field(title, "Name") { title = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(serves, "Serves", Modifier.weight(1f), number = true) { serves = it }
            Field(minutes, "Minutes", Modifier.weight(1f), number = true) { minutes = it }
        }
        Drop(listOf<Meal?>(null) + Meal.entries, meal, { it?.label ?: "Worked out from the recipe" }, title = "Meal") { meal = it }
        Spacer(Modifier.height(4.dp))
        Field(ings, "Ingredients, one on each line", hint = "1 lb ground beef\n2 shallots, minced\nSauce:\n1 cup tomato sauce", lines = 6) { ings = it }
        val names = remember(ings) { ings.lines().filter { it.isNotBlank() && Lines.heading(it) == null }.flatMap { Lines.parse(it) } }
        if (names.isNotEmpty()) {
            val unknown = names.filter { store.book.match(it.name) == null && it.name.isNotBlank() }
            Note(if (unknown.isEmpty()) "All ${names.size} ingredients are recognized." else "Not recognized, so they'll count as missing: ${unknown.take(5).joinToString(", ") { it.name }}")
        }
        Field(steps, "Steps, one on each line", lines = 6) { steps = it }
    }
}

/** The recipe as a QR code: the other phone scans it in this app, or in any app that reads Cooklang. */
@Composable
fun QrDialog(title: String, text: String, onClose: () -> Unit) {
    val bitmap = remember(text) {
        try {
            val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2))
            val px = IntArray(m.width * m.height) { if (m.get(it % m.width, it / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
            android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        } catch (e: Exception) {
            Logs.error("a QR code", e)
            null
        }
    }
    AlertDialog(
        onClose, title = { Text(title, style = MaterialTheme.typography.titleLarge) }, confirmButton = { TextButton(onClose) { Text("Done") } },
        text = {
            Column {
                if (bitmap != null) Image(bitmap, "QR code of the recipe", Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                Note(if (bitmap == null) "This recipe is too long for a QR code. Send it as a file." else "On the other phone: Kitchen Confidential, Scan, and point it here.")
            }
        },
    )
}

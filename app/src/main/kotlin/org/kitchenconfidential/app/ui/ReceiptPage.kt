// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.app.Reader
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/**
 * Getting a receipt in: a photo of the paper, screenshots or a PDF of an order, or its text.
 * It's read on the phone, and what was found is looked over (SetupFilePage) before it's added.
 */
@Composable
fun ReceiptPage(files: List<Uri>, text: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<File>() }
    var busy by remember { mutableStateOf<String?>(null) }
    var wrong by remember { mutableStateOf<String?>(null) }
    /** What was read when nothing could be made of it. */
    var failed by remember { mutableStateOf<List<String>>(emptyList()) }
    var raw by remember { mutableStateOf(false) }

    fun read(what: suspend () -> List<List<String>>) {
        if (busy != null) return
        busy = "Reading it…"
        wrong = null
        failed = emptyList()
        scope.launch {
            try {
                val lines = Receipts.join(what())
                busy = "Looking things up…"
                val (receipt, rows) = understand(store, lines)
                if (rows.isEmpty()) {
                    Logs.add("receipt", "Nothing found in ${lines.size} lines of text")
                    failed = lines
                    wrong = if (lines.isEmpty()) "No text could be read in it. A sharp, straight photo in good light works best." else "It has text in it, but nothing that looks like a list of things bought."
                } else {
                    photos.forEach { it.delete() }
                    photos.clear()
                    nav.swap(Page.SetupFile(rows, receipt, lines))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logs.error("reading a receipt", e)
                wrong = if (e is SecurityException) "That file is locked or can't be read from here. Save a copy without a password, or take screenshots of it." else "That couldn't be read. It's in the error log."
            } finally {
                busy = null
            }
        }
    }

    fun open(uris: List<Uri>) = read {
        val out = ArrayList<List<String>>()
        uris.forEachIndexed { i, u ->
            if (uris.size > 1) busy = "Reading ${i + 1} of ${uris.size}…"
            val f = Files.read(store.app, u) ?: throw java.io.IOException("can't open $u")
            when {
                f.pdf -> out.addAll(Reader.pdf(store.app, u) { n, of -> if (of > 1) busy = "Reading page $n of $of…" })
                f.picture -> out.add(Reader.picture(store.app, u))
                f.page -> out.add(Html.page(f.text))
                else -> out.add(f.text.lines())
            }
        }
        out
    }

    LaunchedEffect(Unit) { if (files.isNotEmpty()) open(files) else if (text.isNotBlank()) read { listOf(text.lines()) } }
    val shoot = rememberCamera(4000) { photos.add(it) }
    val choose = rememberPictures { open(it) }
    val pick = rememberFilesPicker { open(it) }
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    Sheet("From a receipt", onBack, bottom = if (photos.isEmpty() || busy != null) null else ({
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Quiet("The next part", Modifier.weight(1f).height(52.dp), Ic.Camera, onClick = shoot)
            Wide(if (photos.size == 1) "Read it" else "Read all ${photos.size}", Modifier.weight(1f)) { val l = photos.toList(); read { l.map { Reader.picture(it) } } }
        }
    })) {
        if (busy != null) {
            Row(Modifier.padding(vertical = 28.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(28.dp)); Spacer(Modifier.width(16.dp)); Text(busy ?: "", style = MaterialTheme.typography.titleMedium) }
            return@Sheet
        }
        if (wrong != null) Ticket(Modifier.padding(vertical = 8.dp)) {
            Text("That didn't work", style = MaterialTheme.typography.titleMedium)
            Text(wrong!!, style = MaterialTheme.typography.bodyMedium)
            TextButton({ nav.go(Page.AiPrompts()) }, contentPadding = PaddingValues(0.dp)) { Text("Have an AI app read it instead") }
            if (failed.isNotEmpty()) TextButton({ raw = true }, contentPadding = PaddingValues(0.dp)) { Text("Show what was read") }
        }
        if (photos.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (f in photos) Box {
                    Picture(f.path, Modifier.size(150.dp, 210.dp).clipCard(), 500, "Photo of the receipt")
                    FilledTonalIconButton({ photos.remove(f); f.delete() }, Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp)) { Icon(Ic.Close, "Remove this photo", Modifier.size(20.dp)) }
                }
            }
            Note("A long receipt reads best in parts, from the top down. Let them overlap by a line or two.")
            return@Sheet
        }
        Note("Everything you bought, added at once. You look it over first, and things on your grocery list are checked off by themselves.")
        Item("Photograph a paper receipt", "Flat, in good light, close enough that the print is sharp", Ic.Camera, onClick = shoot)
        Item("Choose screenshots", "Of an order in a store's app: pick all of them at once, from the top down", Ic.Photos, onClick = choose)
        Item("Open a file", "A receipt saved as a PDF, a picture or a web page", Ic.Pdf, onClick = { pick(listOf("application/pdf", "image/*", "text/*", "multipart/related", "application/octet-stream")) })
        Item("Paste the text", "Copied from an email or an order page", Ic.Paste, onClick = { val t = clip.getText()?.text; if (t.isNullOrBlank()) store.say("There's no text to paste") else read { listOf(t.lines()) } })
        Section("Where to find it")
        How("Walmart, delivered or picked up", "In the Walmart app or on walmart.com: Account, Purchase history, then the order. Take screenshots of the items, or use its print or share button and save a PDF. Wait until it's delivered, so substitutions are on it.")
        How("Sam's Club", "In the app or on samsclub.com: Account, Purchase history, See details. \"Print receipt\" can save a PDF; screenshots of the items work too.")
        How("Any other store", "A paper receipt or a PDF from an email. Names on those are short, so expect to fix a few the first time. The app remembers them for that store.")
        if (raw) RawText(failed) { raw = false }
        Note("You can also share screenshots or a PDF straight to Kitchen Confidential from the other app. Receipts are read on this phone. Only a barcode it doesn't know may be looked up online, at Open Food Facts.")
    }
}

@Composable
private fun How(title: String, text: String) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What the lines of a receipt mean. Barcodes on it are looked up on the phone, and online for food that isn't on the phone's list. */
private suspend fun understand(store: Store, lines: List<String>): Pair<Receipt, List<SetupRow>> = withContext(Dispatchers.IO) {
    val today = store.today()
    val k = store.kitchen.value
    val r = Receipts.read(lines, today)
    var asked = 0
    val known = HashMap<String, Product?>()
    val rows = Receipts.rows(r, k, store.book, today) { code, food ->
        known.getOrPut(code) {
            val b = Barcode.of(code) ?: return@getOrPut null
            // Not more than a few questions over the internet for one receipt.
            store.lookup.onPhone(b, store.book) ?: if (food && k.settings.online && asked < 12) { asked++; store.lookup.online(b, store.book) } else null
        }
    }
    r to Receipts.compare(k, rows, r.day)
}

/** A picture was shared: only the person knows what it's of. */
@Composable
fun WhatIsItPage(files: List<Uri>, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    Sheet(if (files.size == 1) "What's in this picture?" else "What's in these ${files.size} pictures?", onBack) {
        Item("A receipt or an order", "Add what was bought to the kitchen", Ic.Receipt, onClick = { nav.swap(Page.FromReceipt(files)) })
        if (files.size == 1) Item("A recipe", "A cookbook page or a card, to save", Ic.Book, onClick = { nav.swap(Page.Write(picture = files[0])) })
        Item("My kitchen", "Kept for the weekly review, to go through then", Ic.History, onClick = {
            store.scope.launch {
                val kept = files.mapNotNull { Files.keep(store, it) }
                store.act { k -> k.copy(snaps = k.snaps + kept.map { Snap(java.util.UUID.randomUUID().toString().take(8), it.name, store.today()) }) }
                store.say(if (kept.isEmpty()) "That picture couldn't be opened" else "Saved for the weekly review")
            }
            onBack()
        })
        Note("For a list made from pictures of your shelves, see AI prompts under More.")
    }
}

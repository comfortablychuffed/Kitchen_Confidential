// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import java.io.File
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Files
import org.kitchenconfidential.core.*

/** A dialog the size of the screen. */
@Composable
fun Full(onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A dialog has a window of its own, which doesn't know that the page behind it is light.
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light } } }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box(Modifier.imePadding()) { content() } }
    }
}

/** Finds one of the foods products and recipes count as, or makes a new one. */
@Composable
fun FoodPicker(title: String, start: String = "", allowNew: Boolean = true, note: String? = null, onClose: () -> Unit, onPick: (Food) -> Unit) {
    val store = LocalStore.current
    var q by rememberSaveable { mutableStateOf(start) }
    var making by remember { mutableStateOf(false) }
    val found = remember(q, store.book) {
        if (q.isBlank()) store.book.all.filter { it.common }.sortedBy { it.name }
        else (listOfNotNull(store.book.product(q)) + store.book.search(q)).distinctBy { it.key }
    }
    Full(onClose) {
        Column {
            Head(title, onClose)
            Find(q, "Chicken broth, onion, rice…", Modifier.padding(horizontal = 16.dp), ready = true) { q = it }
            if (note != null) Note(note, Modifier.padding(horizontal = 16.dp))
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                items(found, key = { it.key }) { f -> Item(f.name, f.category.label + if (f.mine) " · yours" else "", onClick = { onPick(f) }) {} }
                if (allowNew && q.isNotBlank() && found.none { it.name.equals(q.trim(), true) }) item(key = "new") {
                    Item("Make \"${Names.title(q)}\" its own food", "For something that isn't in the list", Ic.Add, onClick = { making = true })
                }
                item(key = "end") { Spacer(Modifier.navigationBarsPadding()) }
            }
        }
    }
    if (making) NewFood(q, { making = false }) { making = false; onPick(it) }
}

/** A food of the person's own: elk burger, a local hot sauce. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewFood(start: String, onClose: () -> Unit, onMade: (Food) -> Unit) {
    val store = LocalStore.current
    var name by rememberSaveable { mutableStateOf(Names.title(start)) }
    var category by rememberSaveable { mutableStateOf(Category.OTHER) }
    var place by rememberSaveable { mutableStateOf(Place.PANTRY) }
    var like by remember { mutableStateOf<Food?>(null) }
    var picking by remember { mutableStateOf(false) }
    Full(onClose) {
        Sheet("A new food", onClose, bottom = {
            Wide("Make it", enabled = name.isNotBlank()) {
                val f = Food("my:" + Names.key(name).replace(' ', '-').ifEmpty { System.currentTimeMillis().toString() }, name.trim(), category, place, like?.key, cup = like?.cup, pieces = like?.pieces.orEmpty(), shelf = like?.shelf ?: Shelf())
                store.act { k -> k.copy(foods = k.foods.filter { it.key != f.key } + f) }
                onMade(f)
            }
        }) {
            Field(name, "Name") { name = it }
            Item(like?.let { "Works like ${it.name.lowercase()}" } ?: "Works like…", "Recipes that ask for that will count this. Elk burger works like ground beef.", onClick = { picking = true })
            Section("Kind")
            Pick(Category.entries.filter { it != Category.MEALS }, category, { it.label }) { category = it }
            Section("Usually kept in the")
            Pick(Place.entries, place, { it.label.lowercase() }) { place = it }
        }
    }
    if (picking) FoodPicker("Works like", allowNew = false, onClose = { picking = false }) { like = it; category = it.category; place = it.place; picking = false }
}

/** The phone's file chooser. Call what it returns with the kind of file. */
@Composable
fun rememberFilePicker(onPick: suspend (Uri) -> Unit): (String) -> Unit {
    val store = LocalStore.current
    val then by rememberUpdatedState(onPick)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) store.scope.launch { then(u) } }
    return { type -> l.launch(arrayOf(type)) }
}

/** The same for several files at once. */
@Composable
fun rememberFilesPicker(onPick: suspend (List<Uri>) -> Unit): (List<String>) -> Unit {
    val store = LocalStore.current
    val then by rememberUpdatedState(onPick)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { u -> if (u.isNotEmpty()) store.scope.launch { then(u) } }
    return { types -> l.launch(types.toTypedArray()) }
}

/** Takes a photo with the phone's camera app. The photo is made smaller and kept with the app's own. */
@Composable
fun rememberCamera(max: Int = 1800, onPhoto: (File) -> Unit): () -> Unit {
    val store = LocalStore.current
    val app = LocalContext.current
    val then by rememberUpdatedState(onPhoto)
    var name by rememberSaveable { mutableStateOf("") }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = File(store.photos, name)
        if (ok) store.scope.launch { if (Files.shrink(app, f, max)) then(f) } else f.delete()
    }
    fun go() {
        val f = Files.newPhoto(store)
        name = f.name
        try { take.launch(Files.uri(app, f)) } catch (e: Exception) { store.say("There's no camera app to take a photo with") }
    }
    // The app scans with the camera, so Android wants that allowed before the camera app opens too.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) go() else store.say("Allow the camera in the phone's settings to take photos here") }
    return { if (ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) go() else ask.launch(Manifest.permission.CAMERA) }
}

/** Picks a picture that's already on the phone. */
@Composable
fun rememberGallery(onPhoto: (File) -> Unit): () -> Unit {
    val store = LocalStore.current
    val then by rememberUpdatedState(onPhoto)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) store.scope.launch { Files.keep(store, u)?.let { then(it) } } }
    return { l.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Several pictures at once: the screenshots of one long order. In the order they were picked. */
@Composable
fun rememberPictures(onPick: (List<Uri>) -> Unit): () -> Unit {
    val then by rememberUpdatedState(onPick)
    val l = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { u -> if (u.isNotEmpty()) then(u) }
    return { l.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
fun PhotoPage(file: String, onBack: () -> Unit) {
    val store = LocalStore.current
    Column(Modifier.fillMaxSize()) {
        Head("Photo", onBack)
        Zoom(File(store.photos, file).path, Modifier.fillMaxSize())
    }
}

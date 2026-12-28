// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import org.kitchenconfidential.app.Logs
import org.kitchenconfidential.core.*
import zxingcpp.BarcodeReader

/** The camera, reading barcodes until `paused`. */
@Composable
fun BarcodeCamera(paused: Boolean, torch: Boolean, modifier: Modifier = Modifier, onCode: (text: String, format: BarcodeReader.Format) -> Unit) {
    val app = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val tell by rememberUpdatedState(onCode)
    val stop by rememberUpdatedState(paused)
    val work = remember { Executors.newSingleThreadExecutor() }
    val controller = remember {
        LifecycleCameraController(app).apply {
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            imageAnalysisResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            val reader = BarcodeReader()
            reader.options.apply {
                formats = setOf(BarcodeReader.Format.EAN_13, BarcodeReader.Format.EAN_8, BarcodeReader.Format.UPC_A, BarcodeReader.Format.UPC_E, BarcodeReader.Format.QR_CODE)
                tryHarder = true
                tryRotate = true
                maxNumberOfSymbols = 1
            }
            val main = ContextCompat.getMainExecutor(app)
            setImageAnalysisAnalyzer(work) { image ->
                val r = try { image.use { if (stop) null else reader.read(it).firstOrNull() } } catch (e: Exception) { Logs.error("reading a barcode", e); null }
                val text = r?.text
                if (r != null && !text.isNullOrBlank()) main.execute { if (!stop) tell(text, r.format) }
            }
        }
    }
    DisposableEffect(owner) {
        try { controller.bindToLifecycle(owner) } catch (e: Exception) { Logs.error("the camera", e) }
        onDispose { controller.unbind(); work.shutdown() }
    }
    LaunchedEffect(torch) { try { controller.enableTorch(torch) } catch (e: Exception) { Logs.error("the light", e) } }
    AndroidView({ PreviewView(it).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE; this.controller = controller } }, modifier)
}

/** What a scan turned up, waiting for a tap on "Add". */
private class Scanned(val code: Barcode, val form: PackForm, val known: Boolean, val from: String)

/** The camera on top, the quick menu below. "Fast" adds what the app knows without asking. */
@Composable
fun ScanPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val k by store.kitchen.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(app, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var torch by rememberSaveable { mutableStateOf(false) }
    var fast by rememberSaveable { mutableStateOf(k.packs.size < 40) }
    var now by remember { mutableStateOf<Scanned?>(null) }
    var looking by remember { mutableStateOf<String?>(null) }
    var typing by remember { mutableStateOf(false) }
    val added = remember { mutableStateListOf<String>() }
    var last by remember { mutableStateOf("" to 0L) }

    fun put(f: PackForm) {
        val p = f.pack() ?: return
        val had = store.kitchen.value.packs.map { it.id }.toSet()
        store.act { add(it, p) }
        store.kitchen.value.packs.filter { it.id !in had }.forEach { added.add(0, it.id) }
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun code(text: String, format: BarcodeReader.Format?) {
        if (now != null || looking != null) return
        val t = System.currentTimeMillis()
        // The same thing still in view isn't a second one.
        if (text == last.first && t - last.second < 2500) { last = text to t; return }
        last = text to t
        if (format == BarcodeReader.Format.QR_CODE) {
            // A leftovers label, a recipe, or the address of one.
            if (Label.looks(text) || Cook.looks(text) || text.startsWith("https://")) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); nav.back(); nav.incoming(store, text) }
            return
        }
        val b = Barcode.of(text, format == BarcodeReader.Format.UPC_E) ?: return
        looking = b.code
        scope.launch {
            val kitchen = store.kitchen.value
            val label = b.store
            val key = b.key(kitchen.settings.store)
            val learned = kitchen.learned[key] ?: kitchen.learned[b.code] ?: kitchen.learned[b.key(null)]
            val found = if (learned == null) store.lookup.find(b, store.book, kitchen.settings.online) else null
            val form = when {
                learned != null -> PackForm(store, learned.label, store.book[learned.food], if (label != null) null else learned.size, learned.place, key, label?.price).also { if (label != null) it.size.set(Amt(1.0, U.LB)); if (label != null) it.size.n = "" }
                found != null -> PackForm(store, found.label, store.book[found.food], found.size, null, key)
                else -> PackForm(store, "", null, null, null, key, label?.price)
            }
            if (learned == null && found == null && label == null) Logs.add("barcode", "Not found: ${b.code}")
            looking = null
            if (fast && form.ready && label == null) put(form) else {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                now = Scanned(b, form, learned != null, if (learned != null) "Scanned before" else found?.from ?: if (label != null) "A label from the store's own scale" else "Not in the product list")
            }
        }
    }

    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    // Back closes the quick menu first.
    BackHandler(now != null) { now = null; last = last.first to System.currentTimeMillis() }

    Column(Modifier.fillMaxSize().imePadding()) {
        Head("Scan", onBack) {
            Act(Ic.Torch, if (torch) "Light off" else "Light on", tint = if (torch) MaterialTheme.colorScheme.tertiary else LocalContentColor.current) { torch = !torch }
            Act(Ic.Keyboard, "Type a barcode") { typing = true }
        }
        val s = now
        Box(Modifier.fillMaxWidth().then(if (s == null) Modifier.weight(1f) else Modifier.height(96.dp)).padding(horizontal = 16.dp).clipCard().background(Color.Black)) {
            if (allowed) BarcodeCamera(s != null || typing, torch, Modifier.fillMaxSize()) { t, f -> code(t, f) }
            else Column(Modifier.align(Alignment.Center).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("The camera isn't allowed yet", color = Color.White)
                TextButton({ ask.launch(Manifest.permission.CAMERA) }) { Text("Allow it", color = Color.White) }
            }
            if (s == null) Text(looking?.let { "Looking up $it…" } ?: "Point at a barcode, or the code on a label", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(12.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        if (s != null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Note("${s.from} · ${s.code.code}", Modifier.padding(top = 4.dp))
                key(s) { PackFields(s.form) }
                Spacer(Modifier.height(20.dp))
            }
            Bottom {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Quiet("Skip", Modifier.height(52.dp)) { now = null; last = last.first to System.currentTimeMillis() }
                    Wide(if (s.form.food == null) "Say what it counts as" else "Add", Modifier.weight(1f), Ic.Add, enabled = s.form.ready || s.form.food == null) { if (s.form.food == null) { s.form.asking = true; return@Wide }; put(s.form); now = null; last = last.first to System.currentTimeMillis() }
                }
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding()) {
                Toggle("Fast", fast, "Add what the app knows without asking") { fast = it }
                val mine = added.mapNotNull { id -> k.packs.firstOrNull { it.id == id } }
                if (mine.isNotEmpty()) {
                    Section("Added now", count = mine.size)
                    Column(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState())) {
                        for (p in mine.take(40)) Row(Modifier.fillMaxWidth().clickable { nav.go(Page.EditItem(p.id)) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                                Text(listOf(store.book[p.food]?.name ?: "", p.size.show(), p.place.label).filter { it.isNotEmpty() && it != "1" }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Act(Ic.Close, "Take ${p.label} off") { store.act { remove(it, p.id) }; added.remove(p.id) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    if (typing) TypeCode({ typing = false }) { typing = false; last = "" to 0L; code(it, null) }
}

@Composable
private fun TypeCode(onClose: () -> Unit, onCode: (String) -> Unit) {
    var t by rememberSaveable { mutableStateOf("") }
    val b = Barcode.of(t)
    AlertDialog(
        onClose, title = { Text("Type the barcode", style = MaterialTheme.typography.headlineSmall) },
        text = { Field(t, "The numbers under the bars", number = true, note = if (t.length >= 12 && b == null) "One of the digits is off" else null) { t = it.filter { c -> c.isDigit() } } },
        confirmButton = { TextButton({ onCode(t) }, enabled = b != null) { Text("Look it up") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

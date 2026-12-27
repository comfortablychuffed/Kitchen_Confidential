// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.util.UUID
import org.kitchenconfidential.app.Pictures
import org.kitchenconfidential.core.*

/** A photo now, sorted out at the weekly review. */
@Composable
fun SnapButton() {
    val store = LocalStore.current
    val shoot = rememberCamera { f ->
        store.act { it.copy(snaps = it.snaps + Snap(UUID.randomUUID().toString().take(8), f.name, store.today())) }
        store.say("Saved for the weekly review")
    }
    Act(Ic.Camera, "Photo for the weekly review", onClick = shoot)
}

/** Once a week: the photos taken, whatever got uncertain, and anything else that changed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    // What was asked about when the page opened stays on it, so an answer doesn't make the list jump.
    val asked = rememberSaveable { ArrayList(store.actions().review(store.kitchen.value).map { it.id }) }
    val extra = remember { mutableStateListOf<String>() }
    var picking by remember { mutableStateOf(false) }

    fun finish() {
        val files = k.snaps.map { it.file }
        store.act { x -> x.copy(snaps = emptyList(), packs = x.packs.map { if (it.check) it.copy(check = false) else it }, settings = x.settings.copy(reviewed = today)) }
        files.forEach { File(store.photos, it).delete() }
        store.say("Reviewed. See you next week.")
        onBack()
    }

    Sheet("Weekly review", onBack, bottom = { Wide("Done", icon = Ic.Check) { finish() } }) {
        Note("It doesn't have to be exact.")
        if (k.snaps.isNotEmpty()) {
            Section("Photos from the week", count = k.snaps.size)
            for (s in k.snaps) Column(Modifier.padding(bottom = 14.dp)) {
                Picture(File(store.photos, s.file).path, Modifier.fillMaxWidth().height(230.dp).clipCard().clickable { nav.go(Page.Photo(s.file)) }, 900, "Photo from ${Days.show(s.day, today)}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Days.near(s.day, today).replaceFirstChar { it.uppercase() }, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ picking = true }) { Text("What's in it?") }
                    TextButton({ store.act { it.copy(snaps = it.snaps.filter { x -> x.id != s.id }) }; File(store.photos, s.file).delete() }) { Text("Done with it") }
                }
            }
        }
        val mine = (extra + asked).distinct().mapNotNull { id -> k.packs.firstOrNull { it.id == id } }
        val open = k.packs.filter { p -> !p.meal && p.opened != null && p.id !in extra && p.id !in asked }.sortedBy { store.actions().name(it).lowercase() }
        if (mine.isNotEmpty()) {
            Section("To check", count = mine.size)
            for (p in mine) HowMuch(p, today)
        }
        Section("Anything else you've used?")
        Quiet("Find it in the kitchen", Modifier.fillMaxWidth(), Ic.Search) { picking = true }
        if (open.isNotEmpty()) {
            Section("Open packages", count = open.size)
            for (p in open) HowMuch(p, today)
        }
    }
    if (picking) FromKitchen("What did you use?", k, { picking = false }) { f -> k.packs.filter { it.food == f }.forEach { p -> if (p.id !in extra) extra.add(0, p.id) }; picking = false }
}

/** One package and how much of it is left, answered with a tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HowMuch(p: Pack, today: Int) {
    val store = LocalStore.current
    val name = store.actions().name(p)
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(listOf(p.label.takeIf { !it.equals(name, true) }, leftText(listOf(p)).ifEmpty { "1" }).filterNotNull().joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DayTag(p, today, 3)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy((-4).dp)) {
            if (p.size.u == U.EACH && p.size.n in 2.0..24.0 || p.meal) Stepper(Math.round(p.amt.n).toInt(), range = 0..60) { n -> store.act(if (n == 0) "$name: used up" else null) { setLeft(it, p.id, n.toDouble()) } }
            else for ((part, label) in listOfNotNull((1.0 to "Full").takeIf { p.opened == null }, 0.75 to "¾", 0.5 to "½", 0.25 to "¼")) FilterChip(Math.abs(p.left - part) < 0.06, { store.act { setLeft(it, p.id, p.size.n * part) } }, { Text(label) })
            AssistChip({ store.act("$name: used up") { usedUp(it, p.id) } }, { Text("Used up") })
            AssistChip({ store.act("$name: thrown out") { toss(it, p.id) } }, { Text("Tossed") })
        }
    }
}

/** A photo that can be pinched larger. */
@Composable
fun Zoom(path: String, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    val b by produceState<android.graphics.Bitmap?>(null, path) { value = Pictures.load(app, path, 1600) }
    Box(modifier.clipToBounds().transformable(rememberTransformableState { z, p, _ -> scale = (scale * z).coerceIn(1f, 6f); move = if (scale == 1f) Offset.Zero else move + p })) {
        b?.let { Image(remember(it) { it.asImageBitmap() }, "Photo", Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = move.x, translationY = move.y), contentScale = ContentScale.Fit) }
    }
}

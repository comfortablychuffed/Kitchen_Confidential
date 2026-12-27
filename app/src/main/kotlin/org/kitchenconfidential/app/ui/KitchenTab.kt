// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.Manifest
import android.os.Build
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.kitchenconfidential.app.Alerts
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

/** A line of the kitchen list: a food and all its packages, or one dish of leftovers. */
class FoodRow(val key: String, val name: String, val category: Category, val packs: List<Pack>) {
    val soonest: Pack? = packs.filter { it.expires != null }.minByOrNull { it.expires!! }
}

fun rows(packs: List<Pack>, book: FoodBook): List<FoodRow> = packs.groupBy { it.food }.map { (k, l) ->
    val f = book[k]
    FoodRow(k, if (l[0].meal) l[0].label else f?.name ?: l[0].label, if (l[0].meal) Category.MEALS else f?.category ?: Category.OTHER, l.sortedWith(compareBy({ it.opened == null }, { it.expires ?: Int.MAX_VALUE }, { it.added })))
}.sortedBy { it.name.lowercase() }

/** "¾ left of 16 oz", "3 of 12", "2 × 14.5 oz". */
fun leftText(packs: List<Pack>): String {
    val p = packs[0]
    if (packs.size == 1) return when {
        p.meal -> p.amt.show()
        p.left > 0.97 -> p.size.show().let { if (it == "1") "" else it }
        p.size.u == U.EACH && p.size.n <= 60 -> "${Num.show(p.amt.n)} of ${Num.show(p.size.n)}"
        else -> "${part(p.left)} of ${p.size.show()}"
    }
    if (p.size.u == U.EACH && packs.all { it.size.u == U.EACH }) return Num.show(packs.sumOf { it.amt.n })
    val same = packs.all { it.size == p.size }
    val open = packs.count { it.left < 0.97 }
    return (if (same) "${packs.size} × ${p.size.show()}" else "${packs.size} packages") + if (open == 1) ", one open" else if (open > 1) ", $open open" else ""
}

fun part(d: Double): String = when { d >= 0.97 -> "all"; d >= 0.7 -> "about ¾"; d >= 0.6 -> "about ⅔"; d >= 0.42 -> "about ½"; d >= 0.29 -> "about ⅓"; d >= 0.17 -> "about ¼"; else -> "a little" }

@Composable
fun DayTag(p: Pack, today: Int, soonDays: Int) {
    val e = p.expires ?: return
    val n = e - today
    when {
        n < 0 -> Tag("past ${Days.show(e, today)}", Tone.BAD)
        n <= soonDays -> Tag(if (n == 0) "last day" else if (n == 1) "1 day left" else "$n days left", Tone.SOON)
        n <= 14 -> Tag("$n days left")
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KitchenTab() {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    var query by rememberSaveable { mutableStateOf("") }
    var find by rememberSaveable { mutableStateOf(false) }
    var place by rememberSaveable { mutableStateOf<Place?>(null) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val all = remember(k.packs, k.foods) { rows(k.packs, store.book) }
    val soonDays = k.settings.soonDays
    val shown = remember(all, query, place, nav.soon, today, soonDays) {
        val q = Names.fold(query).lowercase().trim()
        all.mapNotNull { r ->
            val l = r.packs.filter { (place == null || it.place == place) && (!nav.soon || (it.expires != null && it.expires!! - today <= soonDays)) }
            if (l.isEmpty() || (q.isNotEmpty() && q !in Names.fold(r.name).lowercase() && l.none { q in Names.fold(it.label).lowercase() })) null else if (l.size == r.packs.size) r else FoodRow(r.key, r.name, r.category, l)
        }
    }
    val groups = remember(shown, nav.soon) {
        if (nav.soon) listOf(null to shown.sortedBy { it.soonest?.expires ?: Int.MAX_VALUE }) else shown.groupBy { it.category }.toSortedMap(compareBy { if (it == Category.MEALS) -1 else it.ordinal }).map { it.key to it.value }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 150.dp)) {
            item(key = "head") {
                Head("Kitchen") {
                    if (k.packs.isNotEmpty()) {
                        SnapButton()
                        Act(if (find) Ic.Close else Ic.Search, if (find) "Close search" else "Search") { find = !find; query = "" }
                    }
                }
            }
            if (k.packs.isEmpty()) {
                item(key = "start") { Start() }
                return@LazyColumn
            }
            if (find) item(key = "find") { Find(query, "Search the kitchen", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { query = it } }
            item(key = "banner") { Banners(k) }
            item(key = "chips") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val n = k.packs.count { it.expires != null && it.expires!! - today <= soonDays }
                    FilterChip(nav.soon, { nav.soon = !nav.soon }, { Text(if (n > 0) "Use soon ($n)" else "Use soon") }, leadingIcon = { Icon(Ic.Clock, null, Modifier.size(18.dp)) })
                    for (p in Place.entries) FilterChip(place == p, { place = if (place == p) null else p }, { Text(p.label) })
                }
            }
            if (shown.isEmpty()) item(key = "none") {
                Empty(if (nav.soon) "Nothing to use up" else "Nothing here", if (nav.soon) "Nothing runs out in the next $soonDays days." else if (query.isNotEmpty()) "Nothing in the kitchen matches \"$query\"." else "Nothing is kept there.")
            }
            for ((c, l) in groups) {
                if (c != null) stickyHeader(key = "c-${c.key}") { Section(c.label, Modifier.padding(horizontal = 16.dp), l.size, sticky = true) }
                items(l, key = { "r-${it.key}" }) { r -> KitchenRow(r, today, soonDays, Modifier.animateItem()) { open = r.key } }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp).lift(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (k.packs.isNotEmpty()) {
                SmallFloatingActionButton({ nav.go(Page.AddItem()) }, containerColor = MaterialTheme.colorScheme.secondaryContainer) { Icon(Ic.Add, "Add by hand") }
                ExtendedFloatingActionButton({ nav.go(Page.Scan()) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Icon(Ic.Scan, null); Spacer(Modifier.width(10.dp)); Text("Scan", style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
    val key = open
    if (key != null) {
        if (k.packs.any { it.food == key }) ItemSheet(key) { open = null } else LaunchedEffect(key) { open = null }
    }
}

@Composable
private fun KitchenRow(r: FoodRow, today: Int, soonDays: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        r.packs.firstNotNullOfOrNull { it.photo }?.let { f -> Picture(java.io.File(LocalStore.current.photos, f).path, Modifier.padding(end = 12.dp).size(42.dp).clipCard(), 160) }
        Column(Modifier.weight(1f)) {
            Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val labels = r.packs.map { it.label }.distinct().filter { !it.equals(r.name, true) }
            val more = listOf(leftText(r.packs), labels.take(2).joinToString(", ") + if (labels.size > 2) " +${labels.size - 2}" else "").filter { it.isNotEmpty() }.joinToString(" · ")
            if (more.isNotEmpty()) Text(more, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            r.soonest?.let { DayTag(it, today, soonDays) }
            if (!r.packs[0].meal && r.packs.any { it.left < 0.97 }) Gauge(r.packs.sumOf { it.left } / r.packs.size)
        }
    }
}

/** Nothing in the kitchen yet: the ways to fill it. */
@Composable
private fun Start() {
    val nav = LocalNav.current
    val store = LocalStore.current
    val open = rememberFilePicker { nav.incoming(store, it) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("Put in what you have once, and the app keeps up from there. Mix these any way you like.", Modifier.padding(bottom = 14.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val ways = listOf(
            Triple(Ic.Scan, "Scan everything", "Go shelf by shelf with the camera on the barcodes.") to { nav.go(Page.Scan()) },
            Triple(Ic.List, "Tick off the basics", "Spices, baking, condiments: a checklist of what most kitchens have.") to { nav.go(Page.Staples()) },
            Triple(Ic.File, "Open a setup file", "Send Claude a video of your shelves and ask for a setup file.") to { open("*/*") },
            Triple(Ic.Add, "Add by hand", "For produce, meat, and anything without a barcode.") to { nav.go(Page.AddItem()) },
            Triple(Ic.History, "Restore a backup", "From another phone, or after a reinstall.") to { nav.go(Page.BackupSettings()) },
        )
        for ((w, go) in ways) {
            Ticket(Modifier.padding(bottom = 10.dp), onClick = go) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(w.first, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(w.second, style = MaterialTheme.typography.titleLarge)
                        Text(w.third, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun Banners(k: Kitchen) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val app = LocalContext.current
    val today = store.today()
    // The review: on its day, or as soon as a week has gone by since the last one.
    val due = Days.date(today).dayOfWeek.value == k.settings.reviewDay && k.settings.reviewed != today || k.settings.reviewed in 1..(today - 8)
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (due && k.events.any { it.day < today - 3 } || k.snaps.isNotEmpty()) Ticket(onClick = { nav.go(Page.Review()) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.History, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Weekly review", style = MaterialTheme.typography.titleMedium)
                    Text(Alerts.reviewText(store, k), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Ic.Next, null)
            }
        }
        var asked by rememberSaveable { mutableStateOf(false) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            asked = true
            if (!ok) store.act { it.copy(settings = it.settings.copy(alerts = false)) }
        }
        if (Build.VERSION.SDK_INT >= 33 && k.settings.alerts && !asked && !Alerts.allowed(app)) Ticket {
            Text("One reminder a day?", style = MaterialTheme.typography.titleMedium)
            Text("At ${clock(k.settings.alertAt)}: what to use soon and what's running low. Nothing on days there's nothing to say.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 6.dp)) {
                TextButton({ ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Turn on") }
                TextButton({ asked = true; store.act { it.copy(settings = it.settings.copy(alerts = false)) } }) { Text("No thanks") }
            }
        }
        if (k.settings.backup == null && k.packs.size >= 15 && (k.notNow["ask:backup"] ?: 0) <= today) Ticket {
            Text("Keep a copy off this phone?", style = MaterialTheme.typography.titleMedium)
            Text("Pick a place once, like Google Drive, and the app keeps a backup there up to date.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.padding(top = 6.dp)) {
                TextButton({ nav.go(Page.BackupSettings()) }) { Text("Set it up") }
                TextButton({ store.act { it.copy(notNow = it.notNow + ("ask:backup" to today + 60)) } }) { Text("Not now") }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}

fun clock(minutes: Int): String {
    val h = minutes / 60
    return "${if (h % 12 == 0) 12 else h % 12}${if (minutes % 60 == 0) "" else ":%02d".format(minutes % 60)} ${if (h < 12) "AM" else "PM"}"
}

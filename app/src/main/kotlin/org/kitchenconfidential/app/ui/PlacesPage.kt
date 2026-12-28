// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import java.util.UUID
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

private fun things(n: Int) = if (n == 1) "1 thing" else "$n things"

private fun count(k: Kitchen, s: Spot): Int = k.packs.count { if (s.whole) it.place == s.place else it.spot == s.id }

/** The pictures of a place in the kitchen, small, side by side. Tapping one shows only what's there. */
@Composable
fun PlaceStrip(k: Kitchen, place: Place, chosen: String?, onPick: (String?) -> Unit) {
    val nav = LocalNav.current
    val whole = k.spot(place)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SpotCard(whole, "All of it", count(k, whole), chosen == null) { if (chosen == null) nav.go(Page.OneSpot(whole.id)) else onPick(null) }
        for (s in k.spotsIn(place)) SpotCard(s, s.name, count(k, s), chosen == s.id) { if (chosen == s.id) nav.go(Page.OneSpot(s.id)) else onPick(s.id) }
        Column(
            Modifier.size(104.dp, 116.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)).clickable { nav.go(Page.Places()) }.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(Ic.AddPhoto, null, tint = MaterialTheme.colorScheme.primary)
            Text("Locations", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
    if (chosen != null) TextButton({ nav.go(Page.OneSpot(chosen)) }, Modifier.padding(horizontal = 6.dp)) { Text("Pictures of ${k.spot(chosen)?.name ?: "it"}, and what's in it") }
}

@Composable
private fun SpotCard(s: Spot, name: String, n: Int, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(132.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape).clickable(onClick = onClick)) {
        Picture(s.photos.firstOrNull()?.let { File(LocalStore.current.photos, it).path }, Modifier.fillMaxWidth().height(72.dp), 300, "Picture of ${s.name}") { Icon(Ic.Shelves, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.outline) }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(things(n), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Where things are kept: the pantry, fridge and freezer, and the spots inside them. */
@Composable
fun PlacesPage(onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    Sheet("Locations", onBack, bottom = { Wide("Add a location", icon = Ic.Add) { adding = true } }) {
        Note("Take a picture of each, and name the spots inside: the spice cabinet, the fridge door, the drawer by the stove. Things remember their spot, so the next one goes to the same place.")
        for (p in Place.entries) {
            Section(p.label)
            for (s in listOf(k.spot(p)) + k.spotsIn(p)) Row(Modifier.fillMaxWidth().clickable { nav.go(Page.OneSpot(s.id)) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Picture(s.photos.firstOrNull()?.let { File(store.photos, it).path }, Modifier.size(84.dp, 60.dp).clipCard(), 300) { Icon(Ic.AddPhoto, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.outline) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(if (s.whole) "All of the ${p.label.lowercase()}" else s.name, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(things(count(k, s)), s.photos.size.takeIf { it > 0 }?.let { if (it == 1) "1 picture" else "$it pictures" }).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Ic.Next, null, tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
    if (adding) EditSpot(null, Place.PANTRY, { adding = false }) { s -> store.act { saveSpot(it, s) }; nav.go(Page.OneSpot(s.id)) }
}

/** A new spot, or another name or place for one. */
@Composable
fun EditSpot(s: Spot?, start: Place, onClose: () -> Unit, onDone: (Spot) -> Unit) {
    var place by remember { mutableStateOf(s?.place ?: start) }
    AskText(
        if (s == null) "A new location" else "Change it", s?.name ?: "", "Name", if (s == null) "Add" else "Save",
        extra = { Text("It's part of the", Modifier.padding(top = 10.dp)); Pick(Place.entries, place, { it.label }) { place = it } }, onClose = onClose,
    ) { name -> onDone(s?.copy(name = name, place = place) ?: Spot(UUID.randomUUID().toString().take(8), Names.title(name), place)) }
}

/** One place: its pictures, and what's in it. */
@Composable
fun SpotPage(id: String, onBack: () -> Unit) {
    val store = LocalStore.current
    val nav = LocalNav.current
    val k by store.kitchen.collectAsStateWithLifecycle()
    val today = store.today()
    val s = k.spot(id) ?: Place.entries.firstOrNull { it.name == id }?.let { Spot.of(it) }
    if (s == null) { LaunchedEffect(Unit) { onBack() }; return }
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var filling by remember { mutableStateOf(false) }
    fun photo(f: File) = store.act { x -> saveSpot(x, (x.spot(id) ?: s).let { it.copy(photos = it.photos + f.name) }) }
    val shoot = rememberCamera { photo(it) }
    val choose = rememberGallery { photo(it) }
    val here = remember(k.packs, k.foods, s.id) { rows(k.packs.filter { if (s.whole) it.place == s.place else it.spot == s.id }, store.book) }

    Column(Modifier.fillMaxSize()) {
        Head(s.name, onBack) {
            if (!s.whole) Box {
                Act(Ic.Menu, "More") { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename or move") }, { menu = false; edit = true }, leadingIcon = { Icon(Ic.Edit, null) })
                    DropdownMenuItem({ Text("Delete this location") }, { menu = false; delete = true }, leadingIcon = { Icon(Ic.Delete, null) })
                }
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
            item(key = "photos") {
                if (s.photos.isEmpty()) Note("No picture yet. One of the shelf as it looks makes things easier to find.", Modifier.padding(horizontal = 16.dp))
                else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (f in s.photos) Box {
                        Picture(File(store.photos, f).path, Modifier.size(if (s.photos.size == 1) 340.dp else 280.dp, 230.dp).clipCard().clickable { nav.go(Page.Photo(f)) }, 900, "Picture of ${s.name}")
                        FilledTonalIconButton({ store.act("Picture removed") { x -> saveSpot(x, (x.spot(id) ?: s).let { it.copy(photos = it.photos - f) }) } }, Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp)) { Icon(Ic.Close, "Remove this picture", Modifier.size(20.dp)) }
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Quiet(if (s.photos.isEmpty()) "Take a picture" else "Another picture", icon = Ic.Camera, onClick = shoot)
                    Quiet("Choose one", icon = Ic.Photo, onClick = choose)
                }
            }
            item(key = "what") { Section(if (s.whole) "In the ${s.name.lowercase()}" else "What's in it", Modifier.padding(horizontal = 16.dp), here.size) }
            if (here.isEmpty()) item(key = "none") { Note(if (s.whole) "Nothing yet." else "Nothing yet. Tick what's kept here, whole groups at a time if you like.", Modifier.padding(horizontal = 16.dp)) }
            items(here, key = { it.key }) { r ->
                Row(Modifier.fillMaxWidth().clickable { nav.show(r.packs[0]) }.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(leftText(r.packs).ifEmpty { null }, if (s.whole) r.packs.mapNotNull { k.spot(it.spot)?.name }.distinct().joinToString(", ").ifEmpty { null } else null).joinToString(" · ").ifEmpty { "1" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    r.soonest?.let { DayTag(it, today, k.settings.soonDays) }
                }
            }
        }
        if (!s.whole) Bottom { Wide("Put things here", icon = Ic.List) { filling = true } }
    }
    if (edit) EditSpot(s, s.place, { edit = false }) { n -> store.act { saveSpot(it, n) } }
    if (delete) Confirm("Delete ${s.name}?", "What's in it stays in the ${s.place.label.lowercase()}. Its pictures go.", "Delete", danger = true, onClose = { delete = false }) { onBack(); store.act("Deleted ${s.name}") { removeSpot(it, s.id) } }
    if (filling) Fill(s, k, store) { filling = false }
}

/** Ticks what's kept in a spot, out of everything in that part of the kitchen, by type. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Fill(s: Spot, k: Kitchen, store: Store, onClose: () -> Unit) {
    val all = remember { rows(k.packs.filter { it.place == s.place && !it.meal }, store.book) }
    val groups = remember { all.groupBy { it.category }.toSortedMap(compareBy { it.ordinal }) }
    val had = remember { all.filter { r -> r.packs.all { it.spot == s.id } }.map { it.key }.toSet() }
    val on = remember { mutableStateMapOf<String, Boolean>().also { m -> had.forEach { m[it] = true } } }
    var q by remember { mutableStateOf("") }
    fun ids(keys: Collection<String>) = all.filter { it.key in keys }.flatMap { r -> r.packs.map { it.id } }
    Full(onClose) {
        Column(Modifier.fillMaxSize()) {
            Head("In ${s.name}", onClose)
            Find(q, "Search the ${s.place.label.lowercase()}", Modifier.padding(horizontal = 16.dp)) { q = it }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                if (all.isEmpty()) item { Note("Nothing is in the ${s.place.label.lowercase()} yet.") }
                for ((c, l) in groups) {
                    val shown = l.filter { r -> q.isBlank() || r.name.contains(q.trim(), true) || r.packs.any { it.label.contains(q.trim(), true) } }
                    if (shown.isEmpty()) continue
                    stickyHeader(key = c.key) {
                        val full = shown.all { on[it.key] == true }
                        Section(c.label, sticky = true) { TextButton({ shown.forEach { if (full) on.remove(it.key) else on[it.key] = true } }) { Text(if (full) "None of them" else "All of them") } }
                    }
                    items(shown, key = { it.key }) { r ->
                        val here = on[r.key] == true
                        Row(Modifier.fillMaxWidth().clickable { if (here) on.remove(r.key) else on[r.key] = true }.heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(here, null)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(r.name, style = MaterialTheme.typography.titleMedium)
                                val other = r.packs.mapNotNull { p -> k.spot(p.spot)?.takeIf { it.id != s.id }?.name }.distinct()
                                Text(if (other.isEmpty()) leftText(r.packs).ifEmpty { r.packs[0].label } else "Now in ${other.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Bottom {
                val now = on.keys.toSet()
                Wide("Done", icon = Ic.Check) {
                    val put = ids(now - had)
                    val out = ids(had - now)
                    if (put.isNotEmpty() || out.isNotEmpty()) store.act("${s.name}: ${things(now.size)}") { x -> putIn(putIn(x, out, null), put, s.id) }
                    onClose()
                }
            }
        }
    }
}

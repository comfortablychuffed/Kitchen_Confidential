// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.time.LocalDate

/** Days are counted from 1970 (LocalDate.toEpochDay), so they're plain numbers everywhere. */
object Days {
    fun of(d: LocalDate): Int = d.toEpochDay().toInt()
    fun date(d: Int): LocalDate = LocalDate.ofEpochDay(d.toLong())

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /**
     * A date the way people type it or a package prints it: "3/14", "3/14/27", "2027-03-14",
     * "Mar 2027", "MAR 14 27", "3 weeks", "10d", "tomorrow". Without a year it's the next one
     * coming (or up to two months back, for food that's just past its date).
     */
    fun parse(text: String, today: Int): Int? {
        val s = text.trim().lowercase().replace(Regex("^(?:best (?:by|before|if used by)|use by|sell by|exp(?:ires|\\.)?|bb)\\s*:?\\s*"), "").replace(Regex("(?<=\\d)(?:st|nd|rd|th)\\b"), "").replace(",", " ").trim()
        if (s.isEmpty()) return null
        when (s) { "today" -> return today; "tomorrow" -> return today + 1 }
        Regex("^(?:in\\s+)?(\\d+)\\s*(d|days?|w|wks?|weeks?|m|mos?|months?|y|yrs?|years?)$").find(s)?.let { m ->
            val n = m.groupValues[1].toInt()
            if (n > 3650) return null
            val d = date(today)
            return of(when (m.groupValues[2][0]) { 'd' -> d.plusDays(n.toLong()); 'w' -> d.plusWeeks(n.toLong()); 'm' -> d.plusMonths(n.toLong()); else -> d.plusYears(n.toLong()) })
        }
        fun make(y: Int, m: Int, d: Int): Int? = try { of(LocalDate.of(if (y < 100) 2000 + y else y, m, d)) } catch (e: java.time.DateTimeException) { null }
        fun end(y: Int, m: Int): Int? = try { of(LocalDate.of(if (y < 100) 2000 + y else y, m, 1).plusMonths(1).minusDays(1)) } catch (e: java.time.DateTimeException) { null }
        fun next(m: Int, d: Int): Int? {
            val y = date(today).year
            for (yy in y - 1..y + 1) { val x = make(yy, m, d) ?: continue; if (x >= today - 60) return x }
            return null
        }
        Regex("^(\\d{4})[-/. ](\\d{1,2})[-/. ](\\d{1,2})$").find(s)?.let { m -> return make(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        Regex("^(\\d{1,2})[-/. ](\\d{1,2})[-/. ](\\d{2}|\\d{4})$").find(s)?.let { m -> return make(m.groupValues[3].toInt(), m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        Regex("^(\\d{1,2})[-/. ](\\d{4})$").find(s)?.let { m -> return end(m.groupValues[2].toInt(), m.groupValues[1].toInt()) }
        Regex("^(\\d{1,2})[-/. ](\\d{1,2})$").find(s)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            return next(a, b) ?: if (b in 24..60 && a in 1..12) end(b, a) else null // "3/27" is March 27; "13/27" isn't a day
        }
        val word = Regex("[a-z]{3,}").find(s)?.value?.take(3)
        val mon = months.indexOf(word) + 1
        if (mon > 0) {
            val n = Regex("\\d+").findAll(s).map { it.value.toInt() }.toList()
            return when {
                n.isEmpty() -> end(date(today).year.let { y -> if (mon < date(today).monthValue - 1) y + 1 else y }, mon)
                n.size == 1 && n[0] > 31 -> end(n[0], mon)
                n.size == 1 -> next(mon, n[0])
                n[0] > 31 -> make(n[0], mon, n[1])
                else -> make(n[1], mon, n[0])
            }
        }
        return null
    }

    /** "today", "tomorrow", "in 3 days", "2 days ago", then the date. */
    fun near(d: Int, today: Int): String = when (val n = d - today) {
        0 -> "today"
        1 -> "tomorrow"
        -1 -> "yesterday"
        in 2..13 -> "in $n days"
        in -13..-2 -> "${-n} days ago"
        else -> show(d, today)
    }

    fun show(d: Int, today: Int): String {
        val x = date(d)
        val m = months[x.monthValue - 1].replaceFirstChar { it.uppercase() }
        return if (kotlin.math.abs(d - today) < 300) "$m ${x.dayOfMonth}" else "$m ${x.year}"
    }
}

/**
 * One package in the kitchen: a carton, a can, a bag of onions. Two of the same thing are two
 * packs, so each keeps its own date. `amt` is what's left and `size` what a full one holds, in
 * the same unit.
 */
data class Pack(
    val id: String,
    val food: String,
    val label: String,
    val amt: Amt,
    val size: Amt,
    val place: Place,
    val added: Int,
    val expires: Int? = null,
    /** The date is the app's guess, not one read off the package. */
    val guessed: Boolean = false,
    val opened: Int? = null,
    val price: Double? = null,
    val store: String? = null,
    val barcode: String? = null,
    val note: String = "",
    val photo: String? = null,
    /** A finished meal: leftovers, counted in servings. */
    val meal: Boolean = false,
    /** The amount got uncertain; the weekly review asks about it. */
    val check: Boolean = false,
    /** Put here by checking it off the grocery list. Scanning the real one takes its place. */
    val listed: Boolean = false,
    /** Where in the kitchen: the id of one of Kitchen.spots. */
    val spot: String? = null,
    /** What a finished meal was made with, for its label. */
    val made: List<String> = emptyList(),
) {
    val left: Double get() = if (size.n <= 0) 1.0 else (amt.n / size.n).coerceIn(0.0, 1.0)

    fun json(): JsonMap = mapOf(
        "id" to id, "food" to food, "label" to label, "n" to amt.n, "u" to amt.u.name, "size" to size.n, "place" to place.name, "added" to added, "expires" to expires,
        "guessed" to guessed.or(null), "opened" to opened, "price" to price, "store" to store, "barcode" to barcode, "note" to note.ifEmpty { null }, "photo" to photo, "meal" to meal.or(null), "check" to check.or(null), "listed" to listed.or(null),
        "spot" to spot, "made" to made.ifEmpty { null },
    )

    companion object {
        fun from(m: JsonMap): Pack? {
            val u = unit(m.str("u")) ?: return null
            return Pack(
                id = m.str("id") ?: return null, food = m.str("food") ?: return null, label = m.str("label") ?: "", amt = Amt(m.num("n") ?: return null, u), size = Amt(m.num("size") ?: m.num("n")!!, u),
                place = Place.entries.firstOrNull { it.name == m.str("place") } ?: Place.PANTRY, added = m.int("added") ?: 0, expires = m.int("expires"), guessed = m.bool("guessed"), opened = m.int("opened"),
                price = m.num("price"), store = m.str("store"), barcode = m.str("barcode"), note = m.str("note") ?: "", photo = m.str("photo"), meal = m.bool("meal"), check = m.bool("check"), listed = m.bool("listed"),
                spot = m.str("spot"), made = m.strs("made"),
            )
        }
    }
}

internal fun Boolean.or(no: Any?): Any? = if (this) true else no
internal fun unit(s: String?): U? = U.entries.firstOrNull { it.name == s }

enum class What { BUY, USE, TOSS }

/** Something that happened, kept to learn what's bought often, what runs out and what gets thrown out. */
data class Event(val day: Int, val what: What, val food: String, val part: Double = 1.0, val price: Double? = null, val size: Amt? = null, val store: String? = null, val label: String? = null) {
    fun json(): JsonMap = mapOf("d" to day, "w" to what.name, "f" to food, "p" to part.takeIf { it != 1.0 }, "c" to price, "n" to size?.n, "u" to size?.u?.name, "s" to store, "l" to label)

    companion object {
        fun from(m: JsonMap): Event? {
            val u = unit(m.str("u"))
            return Event(
                m.int("d") ?: return null, What.entries.firstOrNull { it.name == m.str("w") } ?: return null, m.str("f") ?: return null, m.num("p") ?: 1.0, m.num("c"),
                m.num("n")?.let { n -> u?.let { Amt(n, it) } }, m.str("s"), m.str("l"),
            )
        }
    }
}

/** A product scanned before: next time it's one tap. */
data class Learned(val label: String, val food: String, val size: Amt? = null, val place: Place? = null) {
    fun json(): JsonMap = mapOf("label" to label, "food" to food, "n" to size?.n, "u" to size?.u?.name, "place" to place?.name)

    companion object {
        fun from(m: JsonMap): Learned? {
            val u = unit(m.str("u"))
            return Learned(m.str("label") ?: return null, m.str("food") ?: return null, m.num("n")?.let { n -> u?.let { Amt(n, it) } }, Place.entries.firstOrNull { it.name == m.str("place") })
        }
    }
}

data class Grocery(
    val id: String, val name: String, val food: String? = null, val amt: Amt? = null, val why: String = "", val done: Boolean = false, val added: Int = 0,
    /** The packs that checking it off put in the kitchen, so unchecking takes them back out. */
    val packs: List<String> = emptyList(),
) {
    fun json(): JsonMap = mapOf("id" to id, "name" to name, "food" to food, "n" to amt?.n, "u" to amt?.u?.name, "why" to why.ifEmpty { null }, "done" to done.or(null), "added" to added, "packs" to packs.ifEmpty { null })

    companion object {
        fun from(m: JsonMap): Grocery? {
            val u = unit(m.str("u"))
            return Grocery(m.str("id") ?: return null, m.str("name") ?: return null, m.str("food"), m.num("n")?.let { n -> u?.let { Amt(n, it) } }, m.str("why") ?: "", m.bool("done"), m.int("added") ?: 0, m.strs("packs"))
        }
    }
}

/** A photo taken during the week, to sort out at the weekly review. */
data class Snap(val id: String, val file: String, val day: Int, val note: String = "") {
    fun json(): JsonMap = mapOf("id" to id, "file" to file, "day" to day, "note" to note.ifEmpty { null })

    companion object {
        fun from(m: JsonMap): Snap? {
            return Snap(m.str("id") ?: return null, m.str("file") ?: return null, m.int("day") ?: 0, m.str("note") ?: "")
        }
    }
}

/**
 * Somewhere food is kept: the spice cabinet, the fridge door, with pictures of it. `place` says
 * how long food keeps there. The pantry, fridge and freezer themselves are spots too, under the
 * place's own name, but only to hold their pictures: a pack in no spot is just "in the pantry".
 */
data class Spot(val id: String, val name: String, val place: Place, val photos: List<String> = emptyList()) {
    /** The pantry, fridge or freezer as a whole. */
    val whole: Boolean get() = id == place.name

    fun json(): JsonMap = mapOf("id" to id, "name" to name, "place" to place.name, "photos" to photos.ifEmpty { null })

    companion object {
        fun of(p: Place) = Spot(p.name, p.label, p)

        fun from(m: JsonMap): Spot? {
            return Spot(m.str("id") ?: return null, m.str("name") ?: return null, Place.entries.firstOrNull { it.name == m.str("place") } ?: Place.PANTRY, m.strs("photos"))
        }
    }
}

/** Something the person wrote about a recipe while cooking it. `step` counts from 0; null is about the whole recipe. */
data class RecipeNote(val id: String, val text: String, val day: Int, val step: Int? = null) {
    fun json(): JsonMap = mapOf("id" to id, "text" to text, "day" to day, "step" to step)

    companion object {
        fun from(m: JsonMap): RecipeNote? {
            return RecipeNote(m.str("id") ?: return null, m.str("text") ?: return null, m.int("day") ?: 0, m.int("step"))
        }
    }
}

data class Made(val times: Int, val last: Int)

data class Settings(
    val alerts: Boolean = true,
    /** Minutes after midnight. */
    val alertAt: Int = 16 * 60,
    val soonDays: Int = 3,
    /** 1 Monday to 7 Sunday. */
    val reviewDay: Int = 7,
    val reviewAt: Int = 17 * 60,
    /** Never counted as missing. */
    val always: Set<String> = setOf("water", "salt", "pepper"),
    /** Offer only swaps that taste much the same. */
    val closeOnly: Boolean = false,
    /** Look up barcodes that aren't on the phone at Open Food Facts. */
    val online: Boolean = true,
    val store: String? = null,
    val stores: List<String> = emptyList(),
    /** Where the backup goes: a folder the person picked. */
    val backup: String? = null,
    val backedUp: Int = 0,
    /** The day of the last weekly review. */
    val reviewed: Int = 0,
    val started: Boolean = false,
) {
    fun json(): JsonMap = mapOf(
        "alerts" to alerts, "alertAt" to alertAt, "soonDays" to soonDays, "reviewDay" to reviewDay, "reviewAt" to reviewAt, "always" to always, "closeOnly" to closeOnly, "online" to online,
        "store" to store, "stores" to stores, "backup" to backup, "backedUp" to backedUp, "reviewed" to reviewed, "started" to started,
    )

    companion object {
        fun from(m: JsonMap): Settings {
            val d = Settings()
            return Settings(
                alerts = m["alerts"] != false, alertAt = m.int("alertAt") ?: d.alertAt, soonDays = m.int("soonDays") ?: d.soonDays, reviewDay = m.int("reviewDay") ?: d.reviewDay, reviewAt = m.int("reviewAt") ?: d.reviewAt,
                always = if (m["always"] == null) d.always else m.strs("always").toSet(), closeOnly = m.bool("closeOnly"), online = m["online"] != false, store = m.str("store"), stores = m.strs("stores"),
                backup = m.str("backup"), backedUp = m.int("backedUp") ?: 0, reviewed = m.int("reviewed") ?: 0, started = m.bool("started"),
            )
        }
    }
}

/**
 * Everything the person has told the app, apart from the recipe files. It never changes in
 * place: every action (Actions.kt) makes a new Kitchen, which is what makes Undo and the tests
 * simple. Saved as one JSON file. To add something new, add a field with a default, and a line
 * in json() and from(): older files still open.
 */
data class Kitchen(
    val packs: List<Pack> = emptyList(),
    val foods: List<Food> = emptyList(),
    /** Foods to always keep on hand. */
    val keep: Set<String> = emptySet(),
    val learned: Map<String, Learned> = emptyMap(),
    val groceries: List<Grocery> = emptyList(),
    val events: List<Event> = emptyList(),
    val snaps: List<Snap> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val hidden: Set<String> = emptySet(),
    val made: Map<String, Made> = emptyMap(),
    val mySwaps: List<MySwap> = emptyList(),
    val swapsOff: Set<String> = emptySet(),
    val avoid: Avoid = Avoid(),
    /** Suggestions the person waved away, until the day given. */
    val notNow: Map<String, Int> = emptyMap(),
    val settings: Settings = Settings(),
    /** The places in the kitchen the person named, and the pictures of them. */
    val spots: List<Spot> = emptyList(),
    /** The spot each food was last put in: the next one goes there by itself. */
    val where: Map<String, String> = emptyMap(),
    /** Notes on recipes, by recipe. */
    val notes: Map<String, List<RecipeNote>> = emptyMap(),
    /** Receipts and files added lately, and the day, to notice one that's added twice. */
    val seen: Map<String, Int> = emptyMap(),
) {
    /** The pantry, fridge or freezer itself, with its pictures. */
    fun spot(p: Place): Spot = spots.firstOrNull { it.id == p.name } ?: Spot.of(p)

    fun spot(id: String?): Spot? = if (id == null) null else spots.firstOrNull { it.id == id }

    /** The spots inside a place, not the place itself. */
    fun spotsIn(p: Place): List<Spot> = spots.filter { it.place == p && !it.whole }

    fun json(): JsonMap = linkedMapOf(
        "app" to "Kitchen Confidential", "version" to VERSION,
        "packs" to packs.map { it.json() }, "foods" to foods.map { it.json() }, "keep" to keep, "learned" to learned.mapValues { it.value.json() },
        "groceries" to groceries.map { it.json() }, "events" to events.map { it.json() }, "snaps" to snaps.map { it.json() }, "favorites" to favorites, "hidden" to hidden,
        "made" to made.mapValues { mapOf("times" to it.value.times, "last" to it.value.last) }, "mySwaps" to mySwaps.map { it.json() }, "swapsOff" to swapsOff,
        "avoid" to mapOf("foods" to avoid.foods, "allergens" to avoid.allergens.map { it.name }, "words" to avoid.words), "notNow" to notNow, "settings" to settings.json(),
        "spots" to spots.map { it.json() }, "where" to where, "notes" to notes.mapValues { (_, l) -> l.map { it.json() } }, "seen" to seen,
    )

    companion object {
        const val VERSION = 1

        fun from(m: JsonMap): Kitchen {
            val av = m["avoid"].asMap() ?: emptyMap()
            return Kitchen(
                packs = m.maps("packs").mapNotNull { Pack.from(it) }, foods = m.maps("foods").mapNotNull { Food.from(it) }, keep = m.strs("keep").toSet(),
                learned = m["learned"].asMap().orEmpty().mapNotNull { (k, v) -> v.asMap()?.let { Learned.from(it) }?.let { k to it } }.toMap(),
                groceries = m.maps("groceries").mapNotNull { Grocery.from(it) }, events = m.maps("events").mapNotNull { Event.from(it) }, snaps = m.maps("snaps").mapNotNull { Snap.from(it) },
                favorites = m.strs("favorites").toSet(), hidden = m.strs("hidden").toSet(),
                made = m["made"].asMap().orEmpty().mapNotNull { (k, v) -> v.asMap()?.let { k to Made(it.int("times") ?: 1, it.int("last") ?: 0) } }.toMap(),
                mySwaps = m.maps("mySwaps").mapNotNull { MySwap.from(it) }, swapsOff = m.strs("swapsOff").toSet(),
                avoid = Avoid(av.strs("foods").toSet(), av.strs("allergens").mapNotNull { n -> Allergen.entries.firstOrNull { it.name == n } }.toSet(), av.strs("words").toSet()),
                notNow = m["notNow"].asMap().orEmpty().mapNotNull { (k, v) -> (v as? Double)?.let { k to it.toInt() } }.toMap(),
                settings = m["settings"].asMap()?.let { Settings.from(it) } ?: Settings(),
                spots = m.maps("spots").mapNotNull { Spot.from(it) }, where = m["where"].asMap().orEmpty().mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap(),
                notes = m["notes"].asMap().orEmpty().mapValues { (_, v) -> v.asList().orEmpty().mapNotNull { x -> x.asMap()?.let { RecipeNote.from(it) } } }.filterValues { it.isNotEmpty() },
                seen = m["seen"].asMap().orEmpty().mapNotNull { (k, v) -> (v as? Double)?.let { k to it.toInt() } }.toMap(),
            )
        }
    }
}

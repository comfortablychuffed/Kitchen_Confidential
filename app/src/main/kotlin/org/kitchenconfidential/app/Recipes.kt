// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kitchenconfidential.core.*

/**
 * All the recipes on the phone. Each is its Cooklang text plus what the lists need to know about
 * it (a Card), worked out once when it's saved. The cards are kept in memory; the text is read
 * when a recipe is opened.
 */
class Recipes(private val store: Store) {
    private val db = object : SQLiteOpenHelper(store.app, "recipes.db", null, 1) {
        override fun onCreate(d: SQLiteDatabase) {
            d.execSQL("CREATE TABLE recipe (id TEXT PRIMARY KEY, src TEXT NOT NULL, title TEXT NOT NULL, meal TEXT NOT NULL, minutes INTEGER, servings REAL, image TEXT, needs TEXT NOT NULL, body TEXT NOT NULL, added INTEGER NOT NULL)")
            d.execSQL("CREATE INDEX recipe_src ON recipe (src)")
        }

        override fun onUpgrade(d: SQLiteDatabase, from: Int, to: Int) {}
    }
    private val prefs = store.app.getSharedPreferences("app", Context.MODE_PRIVATE)
    private val state = MutableStateFlow<List<Card>?>(null)
    /** Null until they're read from the phone. */
    val cards: StateFlow<List<Card>?> = state
    /** What's being fetched, for the screen. */
    val busy = MutableStateFlow<String?>(null)
    /** Something was saved or deleted since the last backup. */
    @Volatile var changed = false
    var toRestore: List<SavedRecipe>? = null

    fun start() {
        store.scope.launch(Dispatchers.IO) {
            try {
                store.keepBefore()
                toRestore?.let { l -> l.forEach { put(it.id, it.source, it.text) } }
                toRestore = null
                val had = prefs.getInt("starter", 0)
                if (had != BuildConfig.VERSION_CODE) { addStarter(); if (had != 0) again() }
                state.value = read()
            } catch (e: Exception) {
                Logs.error("opening the recipes", e)
                state.value = emptyList()
            }
        }
    }

    fun reload() { store.scope.launch(Dispatchers.IO) { if (state.value != null) state.value = read() } }

    private fun read(): List<Card> {
        val out = ArrayList<Card>(2500)
        db.readableDatabase.rawQuery("SELECT id, title, meal, needs, src, minutes, servings, image, added FROM recipe", null).use { c ->
            while (c.moveToNext()) out.add(card(c))
        }
        return withMine(out)
    }

    private fun card(c: Cursor) = Card(
        c.getString(0), c.getString(1), Meal.of(c.getString(2)) ?: Meal.DINNER, c.getString(3).split('\n').mapNotNull { Need.line(it) }, c.getString(4),
        if (c.isNull(5)) null else c.getInt(5), if (c.isNull(6)) null else c.getDouble(6), if (c.isNull(7)) null else c.getString(7), c.getInt(8),
    )

    /** Foods the person added themselves may be what an ingredient means. */
    private fun withMine(cards: List<Card>): List<Card> {
        val book = store.book
        if (book.custom.isEmpty()) return cards
        val words = book.custom.flatMap { f -> (listOf(f.name) + f.names).mapNotNull { Names.words(it).lastOrNull() } }.toSet()
        return cards.map { c ->
            if (c.needs.none { n -> words.any { n.name.contains(it, true) } }) c else c.copy(needs = c.needs.map { n ->
                val f = if (words.any { n.name.contains(it, true) }) book.match(n.name) else null
                if (f != null && f.mine && f.key !in n.foods) n.copy(foods = listOf(f.key) + n.foods) else n
            })
        }
    }

    private fun row(id: String, src: String, title: String, meal: String, minutes: Int?, servings: Double?, image: String?, needs: String, body: String, added: Int) = ContentValues(10).apply {
        put("id", id); put("src", src); put("title", title); put("meal", meal); put("minutes", minutes); put("servings", servings); put("image", image); put("needs", needs); put("body", body); put("added", added)
    }

    private fun put(id: String, src: String, text: String, meal: Meal? = null, added: Int = store.today()): Card {
        val c = Card.of(id, Cook.parse(text), src, store.book, meal, added)
        db.writableDatabase.insertWithOnConflict("recipe", null, row(id, src, c.title, c.meal.name, c.minutes, c.servings, c.image, c.needs.joinToString("\n") { it.line() }, text, c.added), SQLiteDatabase.CONFLICT_REPLACE)
        return c
    }

    /** The recipes that come with the app (scripts/data/sources.json); read again after an update. */
    private fun addStarter() {
        val d = db.writableDatabase
        val t0 = System.currentTimeMillis()
        var n = 0
        d.beginTransaction()
        try {
            d.delete("recipe", "src IN ('tabular', 'lorenz', 'public')", null)
            GZIPInputStream(store.app.assets.open("data/starter.bin")).bufferedReader().forEachLine { l ->
                val m = Json.map(l)
                d.insertWithOnConflict("recipe", null, row(m.str("id")!!, m.str("src")!!, m.str("title")!!, m.str("meal")!!, m.int("min"), m.num("srv"), m.str("img"), m.str("needs")!!, m.str("text")!!, 0), SQLiteDatabase.CONFLICT_REPLACE)
                n++
            }
            d.setTransactionSuccessful()
        } catch (e: java.io.FileNotFoundException) {
            Logs.add("error", "This build has no starter recipes in it")
        } finally {
            d.endTransaction()
        }
        prefs.edit().putInt("starter", BuildConfig.VERSION_CODE).apply()
        Logs.add("recipes", "Added $n starter recipes in ${System.currentTimeMillis() - t0} ms")
    }

    /** After an update the app may know more foods, or read amounts better: go through the saved recipes again. */
    private fun again() {
        val all = db.readableDatabase.rawQuery("SELECT id, src, body, added FROM recipe WHERE src NOT IN ('tabular', 'lorenz', 'public')", null).use { c -> List(c.count) { c.moveToNext(); SavedRecipe(c.getString(0), c.getString(1), c.getString(2)) to c.getInt(3) } }
        for ((r, added) in all) put(r.id, r.source, r.text, added = added)
        if (all.isNotEmpty()) Logs.add("recipes", "Read ${all.size} saved recipes again after the update")
    }

    // ---- one recipe --------------------------------------------------------------------------

    suspend fun text(id: String): String? = withContext(Dispatchers.IO) {
        db.readableDatabase.rawQuery("SELECT body FROM recipe WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getString(0) else null }
    }

    /** Recipe files someone sent, or an assistant made: each is saved under its name, so the same one again takes the place of the first. */
    suspend fun import(files: List<String>, name: String = "Recipe"): List<Card> = files.map { t ->
        val r = Cook.parse(t, name)
        save("shared:" + Names.key(r.title).replace(' ', '-').take(60), "shared", if ("title" in r.meta) t else Cook.withMeta(t, mapOf("title" to r.title)))
    }

    suspend fun save(id: String, src: String, text: String, meal: Meal? = null): Card = withContext(Dispatchers.IO) {
        val c = put(id, src, text, meal)
        changed = true
        state.value = withMine(listOf(c)) + state.value.orEmpty().filter { it.id != id }
        c
    }

    suspend fun delete(id: String): SavedRecipe? = withContext(Dispatchers.IO) {
        val had = db.readableDatabase.rawQuery("SELECT src, body FROM recipe WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) SavedRecipe(id, it.getString(0), it.getString(1)) else null }
        db.writableDatabase.delete("recipe", "id = ?", arrayOf(id))
        changed = true
        state.value = state.value.orEmpty().filter { it.id != id }
        had
    }

    /** For the backup: the person's own, and any others they marked or made. */
    fun mine(k: Kitchen): List<SavedRecipe> {
        val marked = k.favorites + k.made.keys
        val out = ArrayList<SavedRecipe>()
        db.readableDatabase.rawQuery("SELECT id, src, body FROM recipe WHERE src NOT IN ('tabular', 'lorenz', 'public', 'mealdb') OR id IN (${marked.joinToString(",") { "?" }})", marked.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(SavedRecipe(c.getString(0), c.getString(1), c.getString(2)))
        }
        return out
    }

    suspend fun restore(l: List<SavedRecipe>) = withContext(Dispatchers.IO) {
        for (r in l) put(r.id, r.source, r.text)
        state.value = read()
    }

    fun count(src: String): Int = state.value.orEmpty().count { it.source == src }

    // ---- TheMealDB ---------------------------------------------------------------------------

    /** Fetches all of TheMealDB: one small answer for each letter. */
    fun getMealDb() {
        if (busy.value != null) return
        busy.value = "Getting TheMealDB's recipes"
        store.scope.launch(Dispatchers.IO) {
            var n = 0
            try {
                for (letter in 'a'..'z') {
                    busy.value = "Getting TheMealDB's recipes: ${letter.uppercase()}"
                    val meals = Json.map(String(Net.get("https://www.themealdb.com/api/json/v1/1/search.php?f=$letter"))).maps("meals")
                    val d = db.writableDatabase
                    d.beginTransaction()
                    try {
                        for (m in meals) {
                            val id = MealDb.id(m) ?: continue
                            val draft = MealDb.draft(m)?.takeIf { it.good } ?: continue
                            put("mealdb:$id", "mealdb", draft.cook(MealDb.meal(m)))
                            n++
                        }
                        d.setTransactionSuccessful()
                    } finally {
                        d.endTransaction()
                    }
                }
                state.value = read()
                Logs.add("recipes", "TheMealDB: $n recipes")
                store.say("Added $n recipes from TheMealDB")
            } catch (e: Exception) {
                Logs.error("TheMealDB", e)
                state.value = read()
                store.say(if (n > 0) "The connection stopped after $n recipes. Try again to get the rest." else Net.why(e))
            } finally {
                busy.value = null
            }
        }
    }

    fun removeMealDb() {
        store.scope.launch(Dispatchers.IO) {
            db.writableDatabase.delete("recipe", "src = 'mealdb'", null)
            state.value = read()
        }
    }

    // ---- the Cooklang index ------------------------------------------------------------------

    class Found(val id: Long, val title: String, val card: Card, val text: String)

    /** Searches recipes.cooklang.org, which lists recipes people publish as Cooklang files. */
    suspend fun search(words: String, with: List<String>, page: Int): Pair<List<Long>, Int> = withContext(Dispatchers.IO) {
        val q = StringBuilder("https://recipes.cooklang.org/api/search?locale=en&limit=24&page=$page&q=").append(Net.esc(words))
        if (with.isNotEmpty()) q.append("&include_ingredients=").append(Net.esc(with.joinToString(",")))
        val m = Json.map(String(Net.get(q.toString())))
        val ids = m.maps("results").mapNotNull { it.num("id")?.toLong() }
        Logs.add("online", "\"$words\" ${with.joinToString()}: ${ids.size} of ${m["pagination"].asMap()?.int("total")} from the Cooklang index: ${ids.firstOrNull()}")
        ids to (m["pagination"].asMap()?.int("total") ?: 0)
    }

    suspend fun found(id: Long): Found? = withContext(Dispatchers.IO) {
        try {
            val m = Json.map(String(Net.get("https://recipes.cooklang.org/api/recipes/$id")))
            var text = m.str("content") ?: return@withContext null
            val r = Cook.parse(text, m.str("title") ?: "Recipe")
            // The index knows some things the file may not say: its name, a picture, where it's from.
            val extra = listOfNotNull(
                ("title" to m.str("title")).takeIf { "title" !in r.meta }, ("image" to m.str("image_url")).takeIf { r.image == null },
                ("source" to (m.str("source_url") ?: m.str("enclosure_url"))).takeIf { r.url == null },
            ).filter { it.second != null }
            if (extra.isNotEmpty()) text = Cook.withMeta(text, extra.associate { it.first to it.second!! })
            val full = Cook.parse(text)
            Found(id, full.title, Card.of("cook:$id", full, "cooklang", store.book), text)
        } catch (e: Exception) {
            Logs.add("error", "Cooklang recipe $id: $e")
            null
        }
    }

    companion object {
        fun from(c: Card): String = when {
            c.source == "tabular" -> "Tabular Recipes"
            c.source == "lorenz" -> "James Lorenz"
            c.source == "public" -> "Public Domain Recipes"
            c.source == "mealdb" -> "TheMealDB"
            c.source == "cooklang" -> "Cooklang"
            c.source == "mine" -> "Yours"
            c.source == "shared" -> "Shared with you"
            c.source.startsWith("web:") -> c.source.removePrefix("web:")
            else -> c.source
        }

        fun own(c: Card): Boolean = c.source !in setOf("tabular", "lorenz", "public", "mealdb")
    }
}

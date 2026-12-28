// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.kitchenconfidential.core.*

/** A line at the bottom of the screen; `undo` is the kitchen as it was before. */
class Message(val text: String, val undo: Kitchen? = null, val now: Kitchen? = null)

/**
 * The app's one source of truth. Screens read `kitchen` and `cards`; every change goes through
 * `act`, which works out the new kitchen (core/Actions.kt), shows it, and saves it.
 */
class Store(val app: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = AtomicFile(File(app.filesDir, "kitchen.json"))
    /** Has everything in it. Android's own backup keeps this one (res/xml/data_extraction.xml). */
    private val auto = File(app.filesDir, "auto/backup.zip")
    val photos = File(app.filesDir, "photos")

    private val state = MutableStateFlow(Kitchen())
    val kitchen: StateFlow<Kitchen> = state
    private val toSave = Channel<Kitchen>(Channel.CONFLATED)
    private val talk = Channel<Message>(Channel.CONFLATED)
    val messages = talk.receiveAsFlow()

    var book: FoodBook = Core.foods
        private set
    var swaps: SwapBook = Core.swaps
        private set
    val recipes = Recipes(this)
    val lookup = Lookup(app)
    val look = Look(app)
    private val prefs = app.getSharedPreferences("app", Context.MODE_PRIVATE)
    private var backedUp: Kitchen? = null
    /** The kitchen before the last change. */
    private var last: Kitchen? = null

    /** What's being cooked now, the last one started at the end. */
    private val stove = MutableStateFlow(Cooking.read(prefs.getString("cooking", null), System.currentTimeMillis()))
    val cooking: StateFlow<List<Cooking>> = stove

    /** Kept from before an update, until the next one. */
    private val before = File(app.filesDir, "before")
    private val news = MutableStateFlow<Updated?>(null)
    /** Set after an update, until the person has saved a copy or waved it away. */
    val updated: StateFlow<Updated?> = news

    init {
        noticeUpdate()
        state.value = load()
        refresh(null, state.value)
        backedUp = state.value
        scope.launch(Dispatchers.IO) { for (k in toSave) save(k) }
        recipes.start()
    }

    fun today(): Int = Days.of(LocalDate.now())
    fun actions(): Actions = Actions(book, today())

    fun say(text: String) { talk.trySend(Message(text)) }

    /** Makes a change. With `say`, a message with Undo is shown. */
    fun act(say: String? = null, change: Actions.(Kitchen) -> Kitchen) {
        val before = state.value
        val after = try { actions().change(before) } catch (e: Exception) { Logs.error("action", e); say("That didn't work. It's in the error log."); return }
        if (after === before) return
        last = before
        set(after)
        if (say != null) talk.trySend(Message(say, before, after))
    }

    /** A message about the change just made, with Undo. */
    fun tell(text: String) { talk.trySend(Message(text, last, state.value)) }

    fun undo(m: Message) {
        // Only when nothing else happened since.
        if (m.undo != null && state.value === m.now) set(m.undo)
    }

    fun set(k: Kitchen) {
        val before = state.value
        refresh(before, k)
        state.value = k
        toSave.trySend(k)
        if (before.settings != k.settings) Alerts.set(app, k.settings)
        if (before.foods != k.foods) recipes.reload()
    }

    private fun refresh(before: Kitchen?, k: Kitchen) {
        if (before?.foods != k.foods) book = if (k.foods.isEmpty()) Core.foods else Core.foods.with(k.foods)
        if (before?.foods != k.foods || before.mySwaps != k.mySwaps || before.swapsOff != k.swapsOff) swaps = SwapBook(book, Core.text("swaps.txt"), k.mySwaps, k.swapsOff)
    }

    /** Starts cooking something, or keeps how far it is. */
    fun cook(c: Cooking) {
        val now = c.copy(since = System.currentTimeMillis())
        stoveIs(if (stove.value.any { it.recipe == c.recipe }) stove.value.map { if (it.recipe == c.recipe) now else it } else stove.value + now)
    }

    /** It's done, or it isn't being made after all. */
    fun offStove(recipe: String) = stoveIs(stove.value.filter { it.recipe != recipe })

    private fun stoveIs(l: List<Cooking>) {
        stove.value = l
        prefs.edit().putString("cooking", if (l.isEmpty()) null else Cooking.write(l)).apply()
    }

    fun matcher(k: Kitchen): Matcher = Matcher(book, swaps, Stock(book, k.packs, k.settings.always, today()), k.avoid, k.settings.closeOnly)

    // ---- the file ----------------------------------------------------------------------------

    private fun load(): Kitchen {
        try {
            if (file.baseFile.exists()) return Kitchen.from(Json.map(String(file.readFully())))
        } catch (e: Exception) {
            Logs.error("reading the kitchen", e)
            // Keep the file that couldn't be read, and go on from the last backup.
            try { file.baseFile.copyTo(File(app.filesDir, "kitchen-unreadable.json"), overwrite = true) } catch (x: IOException) { Logs.error("keeping it", x) }
        }
        if (auto.exists()) {
            try {
                val c = auto.inputStream().use { Backup.read(it, photos) }
                Logs.add("backup", "Started from the phone's own backup: ${c.kitchen.packs.size} items, ${c.recipes.size} recipes")
                recipes.toRestore = c.recipes
                return c.kitchen.also { toSave.trySend(it) }
            } catch (e: Exception) {
                Logs.error("reading the backup", e)
            }
        }
        return Kitchen()
    }

    private fun save(k: Kitchen) {
        val out = try { file.startWrite() } catch (e: IOException) { Logs.error("saving", e); return }
        try {
            out.write(Json.write(k.json()).toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Logs.error("saving", e)
        }
    }

    // ---- after an update ---------------------------------------------------------------------

    /**
     * Runs before anything is read or changed: when this is another version than last time, the
     * kitchen's file is copied as it is. The backup made from it comes a moment later (keepBefore).
     */
    private fun noticeUpdate() {
        val now = BuildConfig.VERSION_CODE
        // 0.1.0 only wrote down which version its recipes came with.
        val had = prefs.getInt("version", prefs.getInt("starter", 0))
        if (had == now) return
        try {
            if (had in 1 until now && file.baseFile.exists()) {
                before.deleteRecursively()
                before.mkdirs()
                file.baseFile.copyTo(File(before, "kitchen.json"))
                prefs.edit().putString("before", "${had / 10000}.${had / 100 % 100}.${had % 100}").putBoolean("beforeAsked", false).apply()
                Logs.add("update", "From ${had / 10000}.${had / 100 % 100}.${had % 100} to ${BuildConfig.VERSION_NAME}")
            }
        } catch (e: Exception) {
            Logs.error("keeping a copy before the update", e)
        }
        prefs.edit().putInt("version", now).apply()
    }

    /** Makes the copy from before an update a whole backup, with recipes and photos. Called before the recipes are touched. */
    fun keepBefore() {
        val raw = File(before, "kitchen.json")
        val zip = File(before, "backup.zip")
        try {
            if (raw.exists() && !zip.exists()) {
                val k = Kitchen.from(Json.map(raw.readText()))
                val tmp = File(before, "backup.new")
                Backup.write(tmp.outputStream(), k, recipes.mine(k), pictures(k))
                tmp.renameTo(zip)
            }
            if (zip.exists() && !prefs.getBoolean("beforeAsked", true)) news.value = Updated(prefs.getString("before", null) ?: "an older version", zip)
        } catch (e: Exception) {
            Logs.error("the backup from before the update", e)
        }
    }

    /** The backup from before the last update, while it's kept. */
    fun beforeUpdate(): Updated? = File(before, "backup.zip").takeIf { it.exists() }?.let { Updated(prefs.getString("before", null) ?: "an older version", it) }

    fun updateSeen() { prefs.edit().putBoolean("beforeAsked", true).apply(); news.value = null }

    suspend fun saveBefore(to: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val f = beforeUpdate()?.file ?: return@withContext false
            app.contentResolver.openOutputStream(to, "wt")?.use { o -> f.inputStream().use { it.copyTo(o) } } != null
        } catch (e: Exception) {
            Logs.error("saving the backup from before the update", e)
            false
        }
    }

    // ---- backups -----------------------------------------------------------------------------

    /** Called when the app is left: writes the backup, if anything changed. */
    fun leaving() {
        val k = state.value
        if (k === backedUp && !recipes.changed && auto.exists()) return
        backedUp = k
        recipes.changed = false
        scope.launch(Dispatchers.IO) {
            try {
                auto.parentFile?.mkdirs()
                val tmp = File(auto.path + ".new")
                // Android gives an app 25 MB of its own backup: past that, this copy goes without the photos.
                val pictures = pictures(k)
                Backup.write(tmp.outputStream(), k, recipes.mine(k), if (pictures.sumOf { it.length() } < 15_000_000) pictures else emptyList())
                if (!tmp.renameTo(auto)) { auto.delete(); tmp.renameTo(auto) }
                k.settings.backup?.let { to -> copyTo(Uri.parse(to), k) }
            } catch (e: Exception) {
                Logs.error("backup", e)
            }
        }
    }

    private fun pictures(k: Kitchen): List<File> = (k.packs.mapNotNull { it.photo } + k.snaps.map { it.file } + k.spots.flatMap { it.photos }).distinct().map { File(photos, it) }.filter { it.isFile }

    /** Photos nothing uses any more go after two days, when it's too late to undo what let go of them. */
    fun tidy() {
        val used = pictures(state.value).toSet()
        val old = System.currentTimeMillis() - 2 * 86_400_000L
        photos.listFiles()?.filter { it !in used && it.lastModified() < old }?.forEach { it.delete() }
    }

    /** The backup file the person picked, on Drive or anywhere else, written over with the newest. */
    private suspend fun copyTo(to: Uri, k: Kitchen) {
        val ok = try {
            app.contentResolver.openOutputStream(to, "wt")?.use { Backup.write(it, k, recipes.mine(k), pictures(k)) } != null
        } catch (e: Exception) {
            Logs.error("backup file", e)
            false
        }
        withContext(Dispatchers.Main) {
            if (ok) {
                val s = state.value
                val n = s.copy(settings = s.settings.copy(backedUp = today()))
                if (s === k) backedUp = n
                set(n)
            } else say("The backup file couldn't be written. Pick it again under More, Backup.")
        }
    }

    /** Starts keeping a copy in this file, and writes the first one now. */
    fun backUpTo(to: Uri) {
        set(state.value.let { it.copy(settings = it.settings.copy(backup = to.toString())) })
        backedUp = null
        leaving()
        say("Backed up. From now on this file is updated whenever you leave the app.")
    }

    suspend fun readBackup(from: Uri): Backup.Contents? = withContext(Dispatchers.IO) {
        try {
            app.contentResolver.openInputStream(from)?.use { Backup.read(it, photos) }
        } catch (e: Exception) {
            Logs.error("restoring", e)
            null
        }
    }

    fun restore(c: Backup.Contents) {
        val before = state.value
        // Where this phone keeps its own backup file stays as it is.
        set(c.kitchen.copy(settings = c.kitchen.settings.copy(backup = before.settings.backup)))
        scope.launch { recipes.restore(c.recipes) }
        say("Restored ${c.kitchen.packs.size} items and ${c.recipes.size} recipes")
    }
}

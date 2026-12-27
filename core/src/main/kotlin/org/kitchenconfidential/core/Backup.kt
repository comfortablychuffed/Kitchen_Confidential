// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A recipe file in a backup: only the person's own and the ones they marked. */
data class SavedRecipe(val id: String, val source: String, val text: String)

/** A backup is a zip with kitchen.json, the recipes as Cooklang files, and the photos. */
object Backup {
    private const val LIMIT = 64L * 1024 * 1024

    class Contents(val kitchen: Kitchen, val recipes: List<SavedRecipe>, val photos: List<String>)

    fun write(out: OutputStream, kitchen: Kitchen, recipes: List<SavedRecipe>, photos: List<File>) {
        ZipOutputStream(out.buffered()).use { z ->
            fun put(name: String, bytes: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
            put("kitchen.json", Json.write(kitchen.json()).toByteArray())
            val names = HashSet<String>()
            val index = ArrayList<JsonMap>()
            for (r in recipes) {
                val base = "recipes/" + fileName(Cook.parse(r.text, r.id).title)
                var n = "$base.cook"
                var i = 2
                while (!names.add(n)) n = "$base ${i++}.cook"
                put(n, r.text.toByteArray())
                index.add(mapOf("file" to n, "id" to r.id, "source" to r.source))
            }
            put("recipes.json", Json.write(index).toByteArray())
            for (f in photos) if (f.isFile) { z.putNextEntry(ZipEntry("photos/" + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
    }

    /** Reads a backup; photos are written into `photoDir`. Throws when it isn't one of this app's. */
    fun read(input: InputStream, photoDir: File?): Contents {
        var kitchen: Kitchen? = null
        var index: List<JsonMap> = emptyList()
        val texts = HashMap<String, String>()
        val photos = ArrayList<String>()
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name
                when {
                    e.isDirectory -> {}
                    n == "kitchen.json" -> kitchen = Kitchen.from(Json.map(String(limited(z))))
                    n == "recipes.json" -> index = Json.parse(String(limited(z))).asList()?.mapNotNull { it.asMap() } ?: emptyList()
                    n.startsWith("recipes/") -> texts[n] = String(limited(z))
                    n.startsWith("photos/") && photoDir != null -> {
                        // Only a plain file name: an entry can't write anywhere else.
                        val name = n.substringAfterLast('/')
                        if (Regex("^[A-Za-z0-9._-]{1,80}$").matches(name) && !name.startsWith(".")) {
                            photoDir.mkdirs()
                            File(photoDir, name).writeBytes(limited(z))
                            photos.add(name)
                        }
                    }
                }
            }
        }
        val k = kitchen ?: throw IllegalArgumentException("This isn't a Kitchen Confidential backup")
        val recipes = index.mapNotNull { m -> texts[m.str("file")]?.let { SavedRecipe(m.str("id") ?: return@mapNotNull null, m.str("source") ?: "mine", it) } }
        return Contents(k, recipes, photos)
    }

    private fun limited(s: InputStream): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            val n = s.read(buf)
            if (n < 0) return b.toByteArray()
            b.write(buf, 0, n)
            if (b.size() > LIMIT) throw IllegalArgumentException("The backup has a file that is too large")
        }
    }

    fun fileName(title: String): String = Names.fold(title).replace(Regex("[^A-Za-z0-9 ._-]+"), " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(60).ifEmpty { "Recipe" }
}

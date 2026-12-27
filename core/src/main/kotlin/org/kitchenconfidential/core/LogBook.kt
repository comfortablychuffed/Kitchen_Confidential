// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.ArrayDeque

/**
 * The error log: a file, so it outlives a crash. One line per entry, "time<tab>kind<tab>text".
 * Past `maxBytes` it's written again with only the newest lines.
 */
class LogBook(private val file: File, private val keep: Int = 1500, private val maxBytes: Long = 400_000) {
    data class Line(val time: Long, val kind: String, val text: String)

    private val lines = ArrayDeque<Line>()

    init {
        try {
            if (file.exists()) file.forEachLine { s ->
                val p = s.split('\t', limit = 3)
                val t = p[0].toLongOrNull()
                if (p.size == 3 && t != null) { lines.addLast(Line(t, p[1], p[2])); if (lines.size > keep) lines.removeFirst() }
            }
        } catch (e: IOException) {
            // unreadable: start again
        }
    }

    /** Written before this returns, so a crash right after can't lose it. */
    @Synchronized
    fun add(kind: String, text: String, time: Long = System.currentTimeMillis()): Line {
        val l = Line(time, kind, clean(text))
        lines.addLast(l)
        while (lines.size > keep) lines.removeFirst()
        try {
            file.parentFile?.mkdirs()
            if (file.length() > maxBytes) {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(lines.joinToString("") { row(it) })
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            } else FileOutputStream(file, true).use { it.write(row(l).toByteArray()) }
        } catch (e: IOException) {
            // storage full: it's still in memory
        }
        return l
    }

    @Synchronized
    fun all(): List<Line> = lines.toList()

    @Synchronized
    fun clear() { lines.clear(); file.delete() }

    private fun row(l: Line) = "${l.time}\t${l.kind}\t${l.text}\n"

    companion object {
        fun clean(s: String): String = s.replace(Regex("[\\t\\r\\n]+"), " ").let { if (it.length > 4000) it.take(4000) + "…" else it }
    }
}

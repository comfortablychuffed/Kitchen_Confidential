// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

typealias JsonMap = Map<String, Any?>

/**
 * A small JSON reader and writer, so this module needs no libraries. Values are Map, List,
 * String, Double, Boolean and null. Reading is forgiving where recipe pages are sloppy: line
 * breaks inside text, a comma after the last item, and <!-- --> or CDATA around the block.
 */
object Json {
    class Bad(message: String) : IllegalArgumentException(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        val v = p.value(0)
        p.space()
        return v
    }

    fun map(text: String): JsonMap = parse(text).asMap() ?: throw Bad("not an object")

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(b: StringBuilder, v: Any?) {
        when (v) {
            null -> b.append("null")
            is String -> quote(b, v)
            is Boolean -> b.append(v)
            is Double -> b.append(num(v))
            is Float -> b.append(num(v.toDouble()))
            is Number -> b.append(v.toString())
            is Enum<*> -> quote(b, v.name)
            is Map<*, *> -> {
                b.append('{')
                var first = true
                for ((k, x) in v) {
                    if (x == null) continue // an absent key reads back as null
                    if (!first) b.append(',')
                    first = false
                    quote(b, k.toString())
                    b.append(':')
                    put(b, x)
                }
                b.append('}')
            }
            is Iterable<*> -> {
                b.append('[')
                var first = true
                for (x in v) {
                    if (!first) b.append(',')
                    first = false
                    put(b, x)
                }
                b.append(']')
            }
            else -> quote(b, v.toString())
        }
    }

    private fun num(d: Double): String = when {
        d.isNaN() || d.isInfinite() -> "null"
        d == Math.rint(d) && Math.abs(d) < 1e15 -> d.toLong().toString()
        else -> d.toString()
    }

    private fun quote(b: StringBuilder, s: String) {
        b.append('"')
        for (c in s) when {
            c == '"' -> b.append("\\\"")
            c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n")
            c == '\r' -> b.append("\\r")
            c == '\t' -> b.append("\\t")
            c < ' ' || c == '\u2028' || c == '\u2029' -> b.append(String.format("\\u%04x", c.code))
            else -> b.append(c)
        }
        b.append('"')
    }

    private class Parser(val s: String) {
        var i = 0

        fun space() {
            while (i < s.length) {
                val c = s[i]
                if (c <= ' ' || c == '\u00a0' || c == '\ufeff') i++
                else if (c == '<' && s.startsWith("<!--", i)) i += 4
                else if (c == '-' && s.startsWith("-->", i)) i += 3
                else if (c == '<' && s.startsWith("<![CDATA[", i)) i += 9
                else if (c == ']' && s.startsWith("]]>", i)) i += 3
                else if (c == '/' && s.startsWith("//", i)) { while (i < s.length && s[i] != '\n') i++ }
                else return
            }
        }

        fun value(depth: Int): Any? {
            if (depth > 200) throw Bad("too deep")
            space()
            if (i >= s.length) throw Bad("ends early")
            return when (val c = s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c == '+' || c == '.' || c in '0'..'9') number() else throw Bad("unexpected '$c' at $i")
            }
        }

        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw Bad("unexpected word at $i")
            i += w.length
            return v
        }

        private fun number(): Double {
            val from = i
            while (i < s.length && (s[i] in '0'..'9' || s[i] in "+-.eE")) i++
            return s.substring(from, i).toDoubleOrNull() ?: throw Bad("bad number at $from")
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            while (true) {
                space()
                if (i >= s.length) throw Bad("object ends early")
                when (s[i]) {
                    '}' -> { i++; return m }
                    ',' -> { i++; continue }
                    '"' -> {}
                    else -> throw Bad("expected a name at $i")
                }
                val k = str()
                space()
                if (i >= s.length || s[i] != ':') throw Bad("expected ':' at $i")
                i++
                m[k] = value(depth + 1)
            }
        }

        private fun arr(depth: Int): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            while (true) {
                space()
                if (i >= s.length) throw Bad("list ends early")
                when (s[i]) {
                    ']' -> { i++; return l }
                    ',' -> { i++; continue }
                    else -> l.add(value(depth + 1))
                }
            }
        }

        private fun str(): String {
            val b = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw Bad("text ends early")
                val c = s[i++]
                if (c == '"') return b.toString()
                if (c != '\\') { b.append(c); continue }
                if (i >= s.length) throw Bad("text ends early")
                when (val e = s[i++]) {
                    'n' -> b.append('\n')
                    't' -> b.append('\t')
                    'r' -> b.append('\r')
                    'b' -> b.append('\b')
                    'f' -> b.append('\u000c')
                    'u' -> {
                        val h = if (i + 4 <= s.length) s.substring(i, i + 4).toIntOrNull(16) else null
                        if (h == null) throw Bad("bad \\u at $i")
                        b.append(h.toChar())
                        i += 4
                    }
                    else -> b.append(e)
                }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
fun Any?.asMap(): JsonMap? = this as? Map<String, Any?>
fun Any?.asList(): List<Any?>? = this as? List<Any?>

fun JsonMap.str(k: String): String? = (this[k] as? String)?.takeIf { it.isNotBlank() }
fun JsonMap.num(k: String): Double? = when (val v = this[k]) {
    is Double -> v
    is Number -> v.toDouble()
    is String -> v.trim().toDoubleOrNull()
    else -> null
}
fun JsonMap.int(k: String): Int? = num(k)?.toInt()
fun JsonMap.bool(k: String): Boolean = this[k] == true
fun JsonMap.maps(k: String): List<JsonMap> = this[k].asList()?.mapNotNull { it.asMap() } ?: emptyList()
fun JsonMap.strs(k: String): List<String> = this[k].asList()?.mapNotNull { it as? String } ?: emptyList()

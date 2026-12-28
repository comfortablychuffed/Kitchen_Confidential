// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import org.kitchenconfidential.core.*

/** How the kitchen list is put in groups. */
enum class Sorted(val label: String) { TYPE("By type"), DATE("By date"), PLACE("By location") }

/** Labels are made at a real size, so they come out right on a label printer and on paper. */
enum class LabelSize(val label: String, val wide: Double, val high: Double) { SMALL("2 × 1 in", 2.0, 1.0), MEDIUM("3 × 2 in", 3.0, 2.0), LARGE("4 × 3 in", 4.0, 3.0) }

/** How the person left the screens. Kept on this phone; it isn't part of the kitchen or its backup. */
@Stable
class Look(app: Context) {
    private val p: SharedPreferences = app.getSharedPreferences("look", Context.MODE_PRIVATE)

    private inner class Kept<T>(start: T, private val write: SharedPreferences.Editor.(T) -> Unit) : ReadWriteProperty<Look, T> {
        private val state: MutableState<T> = mutableStateOf(start)
        override fun getValue(thisRef: Look, property: KProperty<*>): T = state.value
        override fun setValue(thisRef: Look, property: KProperty<*>, value: T) {
            state.value = value
            val e = p.edit()
            e.write(value)
            e.apply()
        }
    }

    var sort: Sorted by Kept(Sorted.entries.firstOrNull { it.name == p.getString("sort", null) } ?: Sorted.TYPE) { putString("sort", it.name) }

    /** The groups of the kitchen list that are folded up. */
    var folded: Set<String> by Kept(p.getStringSet("folded", null).orEmpty().toSet()) { putStringSet("folded", it) }

    /** Recipes that use what's about to run out come first. */
    var soonFirst: Boolean by Kept(p.getBoolean("soonFirst", true)) { putBoolean("soonFirst", it) }

    /** The unit recipes are shown in. */
    var measure: Measure by Kept(Measure.of(p.getString("measure", null))) { putString("measure", it.name) }

    /** Leftovers get a label to print. */
    var label: Boolean by Kept(p.getBoolean("label", false)) { putBoolean("label", it) }
    var labelSize: LabelSize by Kept(LabelSize.entries.firstOrNull { it.name == p.getString("labelSize", null) } ?: LabelSize.MEDIUM) { putString("labelSize", it.name) }

    fun fold(key: String) { folded = if (key in folded) folded - key else folded + key }
}

/** This version was installed over an older one. `file` is a backup of everything as it was before. */
class Updated(val from: String, val file: java.io.File)

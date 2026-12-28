// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.delay
import org.kitchenconfidential.app.Pictures
import org.kitchenconfidential.app.Store
import org.kitchenconfidential.core.*

val LocalStore = staticCompositionLocalOf<Store> { error("no store") }

/** The top of a screen: a tab's name, or a page's with the way back. */
@Composable
fun Head(title: String, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(start = if (onBack == null) 18.dp else 4.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) Act(Ic.Back, "Back", onClick = onBack)
        Text(title, Modifier.weight(1f).semantics { heading() }, style = if (onBack == null) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Act(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, modifier, enabled = enabled) { Icon(icon, label, tint = if (enabled) tint else tint.copy(alpha = 0.38f)) }
}

/** A page that scrolls as a whole: settings, forms. */
@Composable
fun Sheet(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, bottom: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Head(title, onBack, actions = actions)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).then(if (bottom == null) Modifier.navigationBarsPadding() else Modifier)) {
            content()
            Spacer(Modifier.height(24.dp))
        }
        if (bottom != null) Bottom(bottom)
    }
}

/** Buttons that stay at the bottom, above the keyboard. */
@Composable
fun Bottom(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) { content() }
        }
    }
}

@Composable
fun Wide(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(12.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(onClick, modifier.heightIn(min = 44.dp), enabled = enabled, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)) }
        Text(text)
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, count: Int? = null, sticky: Boolean = false, action: @Composable RowScope.() -> Unit = {}) {
    // One that stays at the top hides the list sliding under it.
    Row((if (sticky) Modifier.background(MaterialTheme.colorScheme.background) else Modifier).then(modifier).fillMaxWidth().padding(top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (count != null) Text("$count", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.weight(1f))
        action()
    }
}

/** A section that folds: the whole line is the button. `hint` shows what's hidden when it's folded. */
@Composable
fun Folding(title: String, open: Boolean, modifier: Modifier = Modifier, count: Int? = null, sticky: Boolean = false, hint: @Composable RowScope.() -> Unit = {}, onToggle: () -> Unit) {
    Row(
        (if (sticky) Modifier.background(MaterialTheme.colorScheme.background) else Modifier).fillMaxWidth().clickable(onClickLabel = if (open) "Fold" else "Unfold", onClick = onToggle).then(modifier).heightIn(min = 52.dp).padding(top = 8.dp, bottom = 4.dp).semantics { stateDescription = if (open) "Open" else "Folded" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (open) Ic.Down else Ic.Next, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f)) {
            Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = if (count == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (count != null) Text("$count", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.outline)
        }
        if (!open) hint()
    }
}

/** A white card on the gray counter. */
@Composable
fun Ticket(modifier: Modifier = Modifier, pad: Dp = 14.dp, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad),
        content = content,
    )
}

enum class Tone { SOON, BAD, SWAP, GOOD, PLAIN }

@Composable
fun Tone.colors(): Pair<Color, Color> {
    val m = LocalMarks.current
    return when (this) {
        Tone.SOON -> m.soon to m.onSoon
        Tone.BAD -> m.bad to m.onBad
        Tone.SWAP -> m.swap to m.onSwap
        Tone.GOOD -> m.good to m.onGood
        Tone.PLAIN -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun Tag(text: String, tone: Tone = Tone.PLAIN, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val (back, front) = tone.colors()
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(back).padding(horizontal = 7.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(14.dp), tint = front); Spacer(Modifier.width(4.dp)) }
        Text(text, color = front, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How full: a small level bar. */
@Composable
fun Gauge(part: Double, modifier: Modifier = Modifier) {
    val low = part <= 0.26
    Box(modifier.size(46.dp, 6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).semantics { contentDescription = "${(part * 100).toInt()} percent left" }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part.toFloat().coerceIn(0.06f, 1f)).clip(CircleShape).background(if (low) LocalMarks.current.onSoon else MaterialTheme.colorScheme.primary))
    }
}

/** One choice out of a few. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Pick(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in options) FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(label(o)) })
    }
}

@Composable
fun Stepper(value: Int, modifier: Modifier = Modifier, range: IntRange = 1..99, onChange: (Int) -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ onChange((value - 1).coerceIn(range)) }, enabled = value > range.first) { Icon(Ic.Remove, "Less") }
        Text("$value", Modifier.widthIn(min = 40.dp).padding(horizontal = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        FilledTonalIconButton({ onChange((value + 1).coerceIn(range)) }, enabled = value < range.last) { Icon(Ic.Add, "More") }
    }
}

/** A text box with the app's usual settings. */
@Composable
fun Field(value: String, label: String, modifier: Modifier = Modifier, hint: String = "", number: Boolean = false, lines: Int = 1, error: String? = null, note: String? = null, done: ImeAction = ImeAction.Next, trailing: (@Composable () -> Unit)? = null, onDone: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, placeholder = if (hint.isEmpty()) null else ({ Text(hint) }), singleLine = lines == 1, minLines = lines, isError = error != null,
        supportingText = (error ?: note)?.let { { Text(it) } }, trailingIcon = trailing, shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(capitalization = if (number) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text, imeAction = if (lines > 1) ImeAction.Default else done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); onDone?.invoke() }, onSearch = { focus.clearFocus(); onDone?.invoke() }, onGo = { focus.clearFocus(); onDone?.invoke() }),
    )
}

/** A search box, filled in rather than outlined. */
@Composable
fun Find(value: String, hint: String, modifier: Modifier = Modifier, ready: Boolean = false, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val here = remember { FocusRequester() }
    if (ready) LaunchedEffect(Unit) { delay(120); runCatching { here.requestFocus() } }
    TextField(
        value, onChange, modifier.focusRequester(here).fillMaxWidth().heightIn(min = 50.dp), placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, leadingIcon = { Icon(Ic.Search, null) },
        trailingIcon = if (value.isEmpty()) null else ({ Act(Ic.Close, "Clear") { onChange("") } }), shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onDone() }),
    )
}

/** An amount being typed: a number and its unit. */
@Stable
class AmountText(start: Amt?) {
    var n by mutableStateOf(start?.let { Num.show(it.n) } ?: "")
    var u by mutableStateOf(start?.u ?: U.EACH)
    val amt: Amt? get() = Num.read(n)?.takeIf { it.first > 0 && it.third.isBlank() }?.let { Amt(it.first, u) }
    fun set(a: Amt?) { n = a?.let { Num.show(it.n) } ?: ""; if (a != null) u = a.u }
}

val sizeUnits = listOf(U.OZ, U.LB, U.FLOZ, U.EACH, U.SERVING, U.PINT, U.QUART, U.GAL, U.G, U.KG, U.ML, U.L, U.CAN, U.JAR, U.BOX, U.BAG, U.BOTTLE, U.PACKAGE, U.LOAF, U.HEAD, U.BUNCH, U.DOZEN, U.STICK, U.SLICE, U.CUP)
val cookUnits = listOf(U.EACH, U.CUP, U.TBSP, U.TSP, U.OZ, U.LB, U.FLOZ, U.G, U.KG, U.ML, U.L, U.CLOVE, U.SLICE, U.STICK, U.CAN, U.JAR, U.PACKAGE, U.HEAD, U.STALK, U.BUNCH, U.SPRIG, U.LEAF, U.PINT, U.QUART, U.SERVING)

fun unitName(u: U): String = when (u) { U.EACH -> "count"; U.KNOB -> "pieces"; else -> u.many.ifEmpty { u.one } }

@Composable
fun Amount(a: AmountText, label: String, modifier: Modifier = Modifier, units: List<U> = sizeUnits) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Field(a.n, label, Modifier.weight(1f), number = true, error = if (a.n.isNotBlank() && a.amt == null) "A number, like 16 or 1½" else null) { a.n = it }
        Drop(if (a.u in units) units else listOf(a.u) + units, a.u, ::unitName, Modifier.weight(1f)) { a.u = it }
    }
}

/** A box that opens a list to choose from. */
@Composable
fun <T> Drop(options: List<T>, value: T, label: (T) -> String, modifier: Modifier = Modifier, title: String? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.padding(top = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)).clickable(onClickLabel = title ?: "Choose") { open = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label(value), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(Ic.Down, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) { for (o in options) DropdownMenuItem({ Text(label(o)) }, { open = false; onPick(o) }) }
    }
}

/** A little box to ask for one line of text. */
@Composable
fun AskText(title: String, start: String, label: String, yes: String = "Save", lines: Int = 1, number: Boolean = false, note: String? = null, okay: (String) -> Boolean = { it.isNotBlank() }, extra: (@Composable () -> Unit)? = null, onClose: () -> Unit, onDone: (String) -> Unit) {
    var t by rememberSaveable { mutableStateOf(start) }
    val here = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { here.requestFocus() } }
    AlertDialog(
        onClose, title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column {
                if (note != null) Note(note)
                Field(t, label, Modifier.focusRequester(here), number = number, lines = lines, done = ImeAction.Done, onDone = { if (okay(t)) { onClose(); onDone(t.trim()) } }) { t = it }
                extra?.invoke()
            }
        },
        confirmButton = { TextButton({ onClose(); onDone(t.trim()) }, enabled = okay(t)) { Text(yes) } }, dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

/** A date, typed the way people write them ("3/14", "Mar 2027", "2 weeks"), or picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateBox(text: String, today: Int, guess: Int?, modifier: Modifier = Modifier, label: String = "Best by", onChange: (String) -> Unit) {
    var pick by remember { mutableStateOf(false) }
    val d = if (text.isBlank()) null else Days.parse(text, today)
    Field(
        text, label, modifier, hint = "3/14, Mar 2027, 2 weeks",
        error = if (text.isNotBlank() && d == null) "Try 3/14, 3/14/27, Mar 2027 or 2 weeks" else null,
        note = if (d != null) dayText(d, today) else if (guess != null) "Left empty: ${dayText(guess, today)}, the usual time" else null,
        trailing = { Act(Ic.Calendar, "Pick a day") { pick = true } }, onChange = onChange,
    )
    if (pick) {
        val s = rememberDatePickerState(initialSelectedDateMillis = (d ?: guess ?: today) * 86_400_000L)
        DatePickerDialog({ pick = false }, confirmButton = { TextButton({ s.selectedDateMillis?.let { onChange(typed(LocalDate.ofEpochDay(it / 86_400_000L))) }; pick = false }) { Text("OK") } }, dismissButton = { TextButton({ pick = false }) { Text("Cancel") } }) { DatePicker(s) }
    }
}

fun typed(d: LocalDate): String = "${d.monthValue}/${d.dayOfMonth}/${d.year}"

/** "Mar 14 (in 3 days)" */
fun dayText(d: Int, today: Int): String = Days.near(d, today).let { n -> Days.show(d, today).let { s -> if (n == s) s else "$s ($n)" } }

@Composable
fun Confirm(title: String, text: String, yes: String, danger: Boolean = false, onClose: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onClose, title = { Text(title, style = MaterialTheme.typography.headlineSmall) }, text = { Text(text) },
        confirmButton = { TextButton({ onClose(); onYes() }) { Text(yes, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun Picture(src: String?, modifier: Modifier = Modifier, px: Int = 300, label: String? = null, empty: @Composable BoxScope.() -> Unit = { Icon(Ic.Dish, null, Modifier.align(Alignment.Center), tint = MaterialTheme.colorScheme.outline) }) {
    val app = LocalContext.current.applicationContext
    val bitmap by produceState<Bitmap?>(src?.let { Pictures.ready(it, px) }, src, px) { value = src?.let { Pictures.load(app, it, px) } }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        val b = bitmap
        if (b != null) Image(remember(b) { b.asImageBitmap() }, label, Modifier.matchParentSize(), contentScale = ContentScale.Crop) else empty()
    }
}

@Composable
fun Empty(title: String, text: String, modifier: Modifier = Modifier, action: @Composable ColumnScope.() -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        action()
    }
}

/** A line of settings: a title, what it does, and something at the end. */
@Composable
fun Item(title: String, text: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null, end: @Composable () -> Unit = { if (onClick != null) Icon(Ic.Next, null, tint = MaterialTheme.colorScheme.outline) }) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 56.dp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        end()
    }
}

@Composable
fun Toggle(title: String, on: Boolean, text: String? = null, icon: ImageVector? = null, onChange: (Boolean) -> Unit) =
    Item(title, text, icon, onClick = { onChange(!on) }) { Switch(on, onChange) }

@Composable
fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

fun Modifier.clipCard(): Modifier = this.clip(RoundedCornerShape(8.dp))

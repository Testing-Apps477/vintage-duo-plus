package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.khumam.gbaduo.emu.Console

/** One line of the [ControlsPage]: what it is, and the button and key it is on. */
class ControlLine(
    val label: String,
    val button: String? = null,
    val key: String? = null,
    /** The heading it is under. */
    val group: String? = null,
    /** Said while it is picked. */
    val help: String? = null,
    /** It has a button and a key, or none yet; otherwise [button] is just what it is set to. */
    val isInput: Boolean = false,
    val clear: (() -> Unit)? = null,
    /** Puts it on one more button or key. */
    val add: (() -> Unit)? = null,
    val pick: () -> Unit,
)

/** Every button and hotkey of one profile. LB and RB go from one console's profile to the next, left and right between hotkeys and buttons. */
class ControlsPage(
    val lines: List<ControlLine>,
    focus: Int,
    back: () -> Unit,
    /** Whose profile it is: null for the one for all consoles. */
    val console: Console?,
    val hotkeys: Boolean,
    val note: String,
    /** The consoles with a profile of their own. */
    val own: Set<Console>,
    /** The keys are listed too. */
    val keyboard: Boolean,
    /** Kept from page to page, so a change leaves the list where it is. */
    val scroll: LazyListState,
    private val turn: (Console?, Boolean) -> Unit,
) : MenuPage("Controller and hotkeys", lines.map { it.label to it.pick }, focus, back, clear = { lines.getOrNull(it)?.clear?.invoke() }, add = { lines.getOrNull(it)?.add?.invoke() }) {
    /** The row the mouse went to: the list doesn't move under it. */
    var pointed = -1

    fun showConsole(next: Console?) { if (next != console) turn(next, hotkeys) }
    fun showHotkeys(next: Boolean) { if (next != hotkeys) turn(console, next) }

    override fun side(by: Int) = turn(console, !hotkeys)
    override fun page(by: Int) = turn(CONSOLES[(CONSOLES.indexOf(console) + by).mod(CONSOLES.size)], hotkeys)

    /** Where a row is in the list, which has the headings too: what to show with it, and itself. */
    fun place(row: Int): Pair<Int, Int> {
        val headings = (0..row).count(::starts)
        return row + headings - (if (starts(row)) 1 else 0) to row + headings
    }
    /** Whether a row is the first below its heading. */
    fun starts(row: Int) = lines[row].group != null && lines[row].group != lines.getOrNull(row - 1)?.group

    companion object { val CONSOLES = listOf<Console?>(null) + Console.entries }
}

@Composable
fun ControlsSheet(page: ControlsPage, onOutside: () -> Unit) {
    val theme = Look.theme
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onOutside), Alignment.Center) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxWidth(0.96f).heightIn(max = maxHeight * 0.94f).pointerInput(Unit) { detectTapGestures { } }
            .background(Color(theme.lavender)).border(3.dp, Color(theme.ink)).padding(16.dp)) {
            Label(page.title, size = 16.sp, bold = true, display = true, maxLines = 1)
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                ControlsPage.CONSOLES.forEach { console ->
                    Tab(console?.label ?: "All", on = console == page.console, Modifier.weight(1f), if (console == null) "" else if (console in page.own) "own" else "as All", faint = console != null && console !in page.own) { page.showConsole(console) }
                }
            }
            Label(page.note, Modifier.padding(top = 8.dp), size = 12.sp, color = theme.inkSoft, maxLines = 2)
            Row(Modifier.padding(top = 10.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Tab("Hotkeys", on = page.hotkeys, Modifier.weight(1f)) { page.showHotkeys(true) }
                Tab("Buttons", on = !page.hotkeys, Modifier.weight(1f)) { page.showHotkeys(false) }
            }
            Lines(page, Modifier.weight(1f, fill = false).padding(top = 10.dp))
            Label(page.lines.getOrNull(page.row)?.help.orEmpty(), Modifier.padding(top = 8.dp).height(34.dp), size = 12.sp, color = theme.inkSoft, maxLines = 2)
            Label(hints(page), Modifier.padding(top = 6.dp), size = 11.sp, bold = true, maxLines = 2)
        }
    }
}

/** What to press, on what was used last. */
private fun hints(page: ControlsPage): String {
    val clears = page.lines.getOrNull(page.row)?.clear != null
    val adds = page.lines.getOrNull(page.row)?.add != null
    fun line(change: String, add: String, clear: String, side: String, console: String, back: String) =
        listOfNotNull("$change: change", if (adds) "$add: add another" else null, if (clears) "$clear: clear" else null, "$side: hotkeys or buttons", "$console: console", "$back: back").joinToString("   ")
    return when (LastUsed.now) {
        LastUsed.CONTROLLER -> line(Pad.short(Pad.A), Pad.short(Pad.Y), Pad.short(Pad.X), "Left/Right", "${Pad.short(Pad.LEFT_BUTTON)}/${Pad.short(Pad.RIGHT_BUTTON)}", Pad.short(Pad.B))
        LastUsed.KEYBOARD -> line("Enter", "Insert", "Delete", "Left/Right", "Page Up/Down", "Esc")
        LastUsed.MOUSE -> "Click a line to change it" + (if (adds) ", its + to add another button or key" else "") + if (clears) ", or its × to clear it." else "."
    }
}

@Composable
private fun Tab(text: String, on: Boolean, modifier: Modifier, below: String? = null, faint: Boolean = false, pick: () -> Unit) {
    val theme = Look.theme
    Column(modifier.background(Color(if (on) theme.yellow else theme.whiteSoft)).border(2.dp, Color(theme.ink)).clickable(remember { MutableInteractionSource() }, null, onClick = pick)
        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(text, size = 12.sp, bold = true, maxLines = 1)
        below?.let { Label(it, size = 9.sp, bold = !faint, color = if (faint && !on) theme.inkSoft else theme.ink, maxLines = 1) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Lines(page: ControlsPage, modifier: Modifier) {
    val state = page.scroll
    LaunchedEffect(page, page.row) {
        if (page.row == page.pointed) return@LaunchedEffect
        page.pointed = -1
        // Once it is laid out.
        withFrameNanos { }
        val (heading, item) = page.place(page.row)
        val shown = state.layoutInfo.visibleItemsInfo
        val fits = shown.any { it.index == heading && it.offset >= 0 } && shown.any { it.index == item && it.offset + it.size <= state.layoutInfo.viewportEndOffset }
        if (!fits) state.scrollToItem(if (shown.isEmpty() || heading <= shown.first().index) heading else (item - shown.size + 2).coerceAtLeast(0))
    }
    LazyColumn(modifier.fillMaxWidth(), state) {
        page.lines.forEachIndexed { i, line ->
            if (page.starts(i)) item { Heading(page, line, i) }
            item {
                Line(page, line, on = page.row == i, Modifier.padding(top = 4.dp).onPointerEvent(PointerEventType.Move) { if (LastUsed.now == LastUsed.MOUSE) { page.pointed = i; page.row = i } }
                    .clickable(remember { MutableInteractionSource() }, null) { page.row = i; line.pick() })
            }
        }
    }
}

/** The group's name, and over the first ones what the columns are. */
@Composable
private fun Heading(page: ControlsPage, line: ControlLine, row: Int) = Row(Modifier.padding(start = 10.dp, top = 12.dp, end = if (page.hotkeys) 34.dp else 64.dp).fillMaxWidth()) {
    @Composable fun Small(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) =
        Label(text.uppercase(), modifier, size = 10.sp, display = true, bold = true, color = Look.theme.inkSoft, align = align, maxLines = 1, spacing = 0.06.em)
    Small(line.group!!, Modifier.weight(if (page.keyboard) 0.5f else 0.6f))
    if (line.isInput && row == 1) {
        Small("Controller", Modifier.weight(0.32f), TextAlign.End)
        if (page.keyboard) Small("Key", Modifier.weight(0.18f), TextAlign.End)
    }
}

@Composable
private fun Line(page: ControlsPage, line: ControlLine, on: Boolean, modifier: Modifier) {
    val theme = Look.theme
    Row(modifier.fillMaxWidth().background(Color(if (on) theme.yellow else theme.whiteSoft)).border(2.dp, Color(theme.ink)).padding(start = 10.dp, end = 4.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(line.label, Modifier.weight(if (page.keyboard && line.isInput) 0.5f else 0.6f), size = 13.sp, bold = true, maxLines = 1)
        @Composable fun Value(text: String?, part: Float) = Label(text ?: if (line.isInput) "–" else "", Modifier.weight(part), size = 12.sp, color = if (text == null) theme.inkSoft else theme.ink, align = TextAlign.End, maxLines = 1)
        Value(line.button, if (page.keyboard && line.isInput) 0.32f else 0.4f)
        if (page.keyboard && line.isInput) Value(line.key, 0.18f)
        // For the mouse.
        @Composable fun Small(text: String, click: (() -> Unit)?) = Box(Modifier.size(30.dp), Alignment.Center) {
            if (on && click != null && LastUsed.now == LastUsed.MOUSE)
                Label(text, Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = click).padding(8.dp, 2.dp), size = 16.sp, bold = true)
        }
        if (!page.hotkeys) Small("+", line.add)
        Small("×", line.clear)
    }
}

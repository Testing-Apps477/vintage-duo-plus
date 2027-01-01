package desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Something to type on a [MenuPage]. */
class MenuField(val label: String, value: String = "", val secret: Boolean = false) {
    var value by mutableStateOf(value)
}

/** One page of the player's menu: rows to pick, moved through with the arrow keys, a controller, the mouse or a finger. */
open class MenuPage(
    val title: String,
    val rows: List<Pair<String, () -> Unit>>,
    focus: Int = 0,
    /** What Back does. */
    val back: () -> Unit,
    /** Said above the rows. */
    val text: String? = null,
    val fields: List<MenuField> = emptyList(),
    /** What Delete, or X on a controller, does to a row. */
    val clear: ((Int) -> Unit)? = null,
    /** What Insert, or Y on a controller, does to a row. */
    val add: ((Int) -> Unit)? = null,
    /** What a right click on a row does. Delete and X do it too on a page without [clear]. */
    val more: ((Int) -> Unit)? = null,
    /** What Y on a controller does to a row. */
    val star: ((Int) -> Unit)? = null,
    /** The rows that are switched on, shown in another color. */
    val on: Set<Int> = emptySet(),
) {
    /** The row the arrow keys or the controller are on. The fields are above the rows: the last one is -1. */
    var row by mutableStateOf(if (fields.isNotEmpty()) -fields.size else focus.coerceIn(0, (rows.size - 1).coerceAtLeast(0)))

    /** The keys on the screen, while a controller types into a field. */
    var typing by mutableStateOf<Typing?>(null)

    fun move(by: Int) { if (rows.size + fields.size > 0) row = (row + fields.size + by).mod(rows.size + fields.size) - fields.size }
    /** Delete, or X on a controller. */
    fun clearOrMore() { (clear ?: more)?.invoke(row) }
    /** Left and right. */
    open fun side(by: Int) {}

    fun type(field: Int) {
        val into = fields[field]
        typing = Typing(into, close = { typing = null }) { typing = null; row = field + 1 - fields.size }
    }
    /** For a window without a game, which has the keys to itself. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        when (event.key) {
            Key.DirectionUp -> move(-1)
            Key.DirectionDown -> move(1)
            Key.DirectionLeft -> { if (fields.isNotEmpty()) return false; side(-1) }
            Key.DirectionRight -> { if (fields.isNotEmpty()) return false; side(1) }
            Key.PageUp -> page(-1)
            Key.PageDown -> page(1)
            Key.Enter -> pick()
            Key.Delete -> { if (fields.isNotEmpty()) return false; clearOrMore() }
            Key.Insert -> { if (fields.isNotEmpty()) return false; add?.invoke(row) }
            Key.Escape -> if (typing != null) typing = null else back()
            else -> return false
        }
        return true
    }

    /** Controller buttons just pressed. */
    open fun onPad(new: Int) {
        typing?.let { return it.onPad(new) }
        when {
            new and Pad.UP != 0 -> move(-1)
            new and Pad.DOWN != 0 -> move(1)
            new and Pad.LEFT != 0 -> side(-1)
            new and Pad.RIGHT != 0 -> side(1)
            new and Pad.LEFT_BUTTON != 0 -> page(-1)
            new and Pad.RIGHT_BUTTON != 0 -> page(1)
            new and Pad.A != 0 -> if (row < 0) type(row + fields.size) else pick()
            new and Pad.X != 0 -> clearOrMore()
            new and Pad.Y != 0 -> (add ?: star)?.invoke(row)
            new and Pad.B != 0 -> back()
        }
    }

    /** Eight rows at once. */
    open fun page(by: Int) { row = (row + 8 * by).coerceIn(0, (rows.size - 1).coerceAtLeast(0)) }

    /** From a field, Enter does the first row: Sign in, Save. */
    fun pick() { rows.getOrNull(row.coerceAtLeast(0))?.second?.invoke() }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MenuWindow(page: MenuPage, onOutside: () -> Unit) {
    if (page is AchievementPage) return AchievementList(page, onOutside)
    if (page is ControlsPage) return ControlsSheet(page, onOutside)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x99000000))
        .clickable(remember { MutableInteractionSource() }, null, onClick = onOutside), contentAlignment = Alignment.Center) {
        // A click between the rows is not a click beside the menu.
        val beside = page is SavesPage && maxWidth >= 760.dp
        Column(Modifier.widthIn(max = if (beside) 800.dp else 460.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight * 0.94f).pointerInput(Unit) { detectTapGestures { } }
            .background(Color(Look.theme.lavender)).border(3.dp, Color(Look.theme.ink)).padding(18.dp)) {
            Label(page.title, Modifier.padding(bottom = 12.dp), size = 16.sp, bold = true, display = true, maxLines = 2)
            page.text?.let { Label(it, Modifier.padding(bottom = 12.dp), size = 13.sp) }
            val asked = remember(page) { page.fields.map { FocusRequester() } }
            page.fields.forEachIndexed { i, field ->
                Label(field.label, Modifier.padding(bottom = 4.dp), size = 12.sp, bold = true)
                val at = i - page.fields.size
                BasicTextField(field.value, { field.value = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    .focusRequester(asked[i]).onFocusChanged { if (it.isFocused && page.typing == null) page.row = at }
                    .background(Color(if (page.row == at && LastUsed.now != LastUsed.MOUSE) Look.theme.yellow else Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink)).padding(10.dp),
                    textStyle = TextStyle(Color(Look.theme.ink), 14.sp, fontFamily = Look.body), singleLine = true, cursorBrush = SolidColor(Color(Look.theme.ink)),
                    visualTransformation = if (field.secret) PasswordVisualTransformation() else VisualTransformation.None)
            }
            LaunchedEffect(page, page.row) { asked.getOrNull(page.row + page.fields.size)?.requestFocus() }
            page.typing?.let { KeysOnScreen(it); return@Column }
            val state = rememberLazyListState((page.row - 3).coerceAtLeast(0))
            LaunchedEffect(page, page.row) {
                val shown = state.layoutInfo.visibleItemsInfo
                if (shown.isEmpty() || page.row < 0) return@LaunchedEffect
                val fits = shown.any { it.index == page.row && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }
                if (!fits) state.scrollToItem(if (page.row <= shown.first().index) page.row else (page.row - shown.size + 2).coerceAtLeast(0))
            }
            val rows: @Composable (Modifier) -> Unit = { modifier -> LazyColumn(modifier, state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(page.rows) { i, (text, action) ->
                    // Windows draws ▶ as a colored picture.
                    PixelButton(text.replace('▶', '►'), Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Move) { if (LastUsed.now == LastUsed.MOUSE) page.row = i }
                        .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) page.more?.invoke(i) }, lightUp = false,
                        // The cursor's color leaves the ON in its own, so it still shows whether the row is on.
                        fill = if (i == page.row) Look.theme.yellow else if (i in page.on) Look.theme.mint else Look.theme.whiteSoft, align = Alignment.CenterStart,
                        mark = if (i in page.on) Look.theme.mint else null, onClick = action)
                }
            } }
            val picture = (page as? SavesPage)?.pictures?.getOrNull(page.row)
            when {
                picture == null -> rows(Modifier)
                beside -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    rows(Modifier.weight(1f))
                    SlotPictureBox(picture, Modifier.size(360.dp, 270.dp))
                }
                else -> { SlotPictureBox(picture, Modifier.fillMaxWidth().height(200.dp)); Spacer(Modifier.height(12.dp)); rows(Modifier) }
            }
        }
    }
}

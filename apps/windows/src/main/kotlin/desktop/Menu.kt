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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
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
) {
    /** The row the arrow keys or the controller are on. */
    var row by mutableStateOf(focus.coerceIn(0, (rows.size - 1).coerceAtLeast(0)))

    /** Left and right, for a page with something beside it. */
    open fun side(by: Int) {}

    fun move(by: Int) { if (rows.isNotEmpty()) row = (row + by).mod(rows.size) }
    /** For a window without a game, which has the keys to itself. */
    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        when (event.key) {
            Key.DirectionUp -> move(-1)
            Key.DirectionDown -> move(1)
            Key.DirectionLeft -> side(-1)
            Key.DirectionRight -> side(1)
            Key.Enter -> pick()
            Key.Escape -> back()
            else -> return false
        }
        return true
    }

    /** Controller buttons just pressed. */
    open fun onPad(new: Int) {
        when {
            new and Pad.UP != 0 -> move(-1)
            new and Pad.DOWN != 0 -> move(1)
            new and Pad.LEFT != 0 -> side(-1)
            new and Pad.RIGHT != 0 -> side(1)
            new and Pad.LEFT_BUTTON != 0 -> row = (row - 8).coerceAtLeast(0)
            new and Pad.RIGHT_BUTTON != 0 -> row = (row + 8).coerceAtMost(rows.size - 1)
            new and Pad.A != 0 -> pick()
            new and Pad.B != 0 -> back()
        }
    }

    fun pick() { rows.getOrNull(row)?.second?.invoke() }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MenuWindow(page: MenuPage, onOutside: () -> Unit) {
    if (page is AchievementPage) return AchievementList(page, onOutside)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x99000000))
        .clickable(remember { MutableInteractionSource() }, null, onClick = onOutside), contentAlignment = Alignment.Center) {
        // A click between the rows is not a click beside the menu.
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(0.94f).heightIn(max = maxHeight * 0.94f).pointerInput(Unit) { detectTapGestures { } }
            .background(Color(Look.theme.lavender)).border(3.dp, Color(Look.theme.ink)).padding(18.dp)) {
            Label(page.title, Modifier.padding(bottom = 12.dp), size = 16.sp, bold = true, display = true, maxLines = 2)
            page.text?.let { Label(it, Modifier.padding(bottom = 12.dp), size = 13.sp) }
            val first = remember(page) { FocusRequester() }
            page.fields.forEachIndexed { i, field ->
                Label(field.label, Modifier.padding(bottom = 4.dp), size = 12.sp, bold = true)
                BasicTextField(field.value, { field.value = it }, Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    .let { if (i == 0) it.focusRequester(first) else it }
                    .background(Color(Look.theme.whiteSoft)).border(3.dp, Color(Look.theme.ink)).padding(10.dp),
                    textStyle = TextStyle(Color(Look.theme.ink), 14.sp, fontFamily = Look.body), singleLine = true, cursorBrush = SolidColor(Color(Look.theme.ink)),
                    visualTransformation = if (field.secret) PasswordVisualTransformation() else VisualTransformation.None)
            }
            if (page.fields.isNotEmpty()) LaunchedEffect(page) { first.requestFocus() }
            val state = rememberLazyListState((page.row - 3).coerceAtLeast(0))
            LaunchedEffect(page, page.row) {
                val shown = state.layoutInfo.visibleItemsInfo
                if (shown.isEmpty()) return@LaunchedEffect
                val fits = shown.any { it.index == page.row && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }
                if (!fits) state.scrollToItem(if (page.row <= shown.first().index) page.row else (page.row - shown.size + 2).coerceAtLeast(0))
            }
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(page.rows) { i, (text, action) ->
                    // Windows draws ▶ as a colored picture.
                    PixelButton(text.replace('▶', '►'), Modifier.fillMaxWidth().onPointerEvent(PointerEventType.Move) { page.row = i }, lightUp = false,
                        fill = if (i == page.row) Look.theme.yellow else Look.theme.whiteSoft, align = Alignment.CenterStart, onClick = action)
                }
            }
        }
    }
}

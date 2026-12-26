package desktop

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp

/**
 * Moving through the library's window with the arrow keys or a controller. What can be clicked can have the focus; the one
 * that has it is lit up, unless the mouse is used.
 */
object Focus {
    /** What the picked thing does: [options] is X on a controller. */
    class Target(val click: () -> Unit, val options: (() -> Unit)?)

    /** What this page does with the buttons that aren't about the picked thing. Each page sets its own. */
    class Page(val first: FocusRequester, /** LB and RB. */ val turn: (Int) -> Unit = {}, /** Y. */ val search: () -> Unit = {}, /** Start. */ val menu: () -> Unit = {})

    var page: Page? = null
    private var target: Target? = null
    private var last: FocusRequester? = null
    var manager: FocusManager? = null

    internal fun gained(what: Target, at: FocusRequester) { target = what; last = at }
    internal fun lost(what: Target) { if (target === what) target = null }

    fun move(direction: FocusDirection) {
        if (target != null) { manager?.moveFocus(direction); return }
        // Nowhere yet, or what had it is gone.
        for (at in listOfNotNull(last, page?.first)) if (runCatching { at.requestFocus() }.isSuccess && target != null) return
    }

    fun onPad(new: Int) {
        when {
            new and Pad.UP != 0 -> move(FocusDirection.Up)
            new and Pad.DOWN != 0 -> move(FocusDirection.Down)
            new and Pad.LEFT != 0 -> move(FocusDirection.Left)
            new and Pad.RIGHT != 0 -> move(FocusDirection.Right)
            new and Pad.LEFT_BUTTON != 0 -> page?.turn?.invoke(-1)
            new and Pad.RIGHT_BUTTON != 0 -> page?.turn?.invoke(1)
            new and Pad.A != 0 -> target?.click?.invoke() ?: move(FocusDirection.Down)
            new and Pad.X != 0 -> target?.options?.invoke()
            new and Pad.Y != 0 -> page?.search?.invoke()
            new and Pad.START != 0 -> page?.menu?.invoke()
        }
    }
}

/** Sets what the page's buttons do while it is shown, and puts the focus on [first] when it opens for a controller. */
@Composable
fun FocusPage(first: FocusRequester, ready: Boolean = true, /** Another one of these is a new page. */ part: Any? = null, turn: (Int) -> Unit = {}, search: () -> Unit = {}, menu: () -> Unit = {}) {
    val manager = LocalFocusManager.current
    val page = Focus.Page(first, turn, search, menu)
    SideEffect { Focus.page = page; Focus.manager = manager }
    LaunchedEffect(ready, part) { if (ready && LastUsed.now != LastUsed.MOUSE) { withFrameNanos { }; runCatching { first.requestFocus() } } }
}

/** [clickable], that the arrow keys and a controller can go to too. [onFocus] is told when they do. */
fun Modifier.pressable(source: MutableInteractionSource, at: FocusRequester? = null, options: (() -> Unit)? = null, onFocus: (() -> Unit)? = null, onClick: () -> Unit) = composed {
    val own = remember { FocusRequester() }
    val click by rememberUpdatedState(onClick)
    val more by rememberUpdatedState(options)
    val picked by rememberUpdatedState(onFocus)
    val target = remember { Focus.Target({ click() }, { more?.invoke() }) }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { Focus.lost(target) } }
    val lit = focused && LastUsed.now != LastUsed.MOUSE
    let { if (at != null) it.focusRequester(at) else it }.focusRequester(own)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) { Focus.gained(target, own); if (LastUsed.now != LastUsed.MOUSE) picked?.invoke() } else Focus.lost(target)
        }
        .drawWithContent {
            drawContent()
            // Around it, so its own outline stays.
            val out = 2.dp.toPx()
            if (lit) drawRect(Color(Look.theme.coral), Offset(-out, -out), Size(size.width + out * 2, size.height + out * 2), style = Stroke(5.dp.toPx()))
        }
        .clickable(source, null, onClick = onClick)
}

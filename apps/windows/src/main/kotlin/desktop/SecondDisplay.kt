package desktop

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

/** A display besides the game's that the companion or the guide fills whenever it is there, like a tablet that streams the PC. UI thread. */
class SecondDisplay {
    private val prefs = AppFiles.context.getSharedPreferences("second_display", Context.MODE_PRIVATE)
    /** Where the first version with a guide kept it. */
    private val before = AppFiles.context.getSharedPreferences("guide", Context.MODE_PRIVATE)

    var on by mutableStateOf(prefs.getBoolean("on", before.getBoolean("display", false)))
        private set
    /** The one to use; null for any. */
    var wanted by mutableStateOf(prefs.getString("name", before.getString("display_name", null)))
        private set
    /** The one that is filled now. */
    var display by mutableStateOf<Display?>(null)
        private set

    fun use(on: Boolean, name: String? = null) {
        this.on = on
        wanted = name
        prefs.edit().putBoolean("on", on).putString("name", name).apply()
    }

    /** Looks for the display: one that came, or went. [game]: where the game is. [shown]: there is something to put on it. True when it changed. */
    fun follow(game: GraphicsDevice?, shown: Boolean): Boolean {
        val next = if (!on || !shown || game == null) null else others(game).let { free ->
            free.firstOrNull { it.id == wanted } ?: free.firstOrNull { it.id == display?.id } ?: free.lastOrNull()
        }
        if (next == display) return false
        display = next
        return true
    }

    /** Fills it with [content]. It never takes the keyboard or the controller from the game. */
    @Composable
    fun Screen(title: String, close: () -> Unit, content: @Composable () -> Unit) {
        val on = display ?: return
        key(on) {
            val at = on.bounds
            Window(close, remember { WindowState(position = WindowPosition(at.x.dp, at.y.dp), size = DpSize(at.width.dp, at.height.dp)) },
                title = title, undecorated = true, resizable = false, focusable = false, alwaysOnTop = true) { content() }
        }
    }

    data class Display(val id: String, val name: String, val bounds: Rectangle)

    companion object {
        /** Every display Windows has extended the desktop to but [game]'s, in its order: a new one is the last. */
        fun others(game: GraphicsDevice?): List<Display> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapIndexed { i, it ->
            val mode = it.displayMode
            Display(it.iDstring, "Display ${i + 1}, ${mode.width} x ${mode.height}", it.defaultConfiguration.bounds)
        }.filter { it.id != game?.iDstring }
    }
}

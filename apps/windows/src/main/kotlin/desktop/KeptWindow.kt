package desktop

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * A window that comes back the size and place it was left, and always fits its screen: a window bigger than the screen has
 * its edges, the way to resize it, out of reach. Compose's dp are AWT's own units here.
 */
class KeptWindow(private val name: String, usual: DpSize, fullscreen: Boolean = false) {
    private val prefs = AppFiles.context.getSharedPreferences("windows", Context.MODE_PRIVATE)

    var fullscreen by mutableStateOf(fullscreen)

    /** How it is when it doesn't fill the screen. */
    private var size = usual
    private var position: WindowPosition = WindowPosition(Alignment.Center)
    private var maximized = prefs.getBoolean("$name.maximized", false)

    init {
        val saved = prefs.getString(name, null)?.split(' ')?.mapNotNull { it.toIntOrNull() }
        var screen = bounds()
        if (saved?.size == 4) {
            val at = Rectangle(saved[0], saved[1], saved[2], saved[3])
            // Only where a screen still is: the tablet it was on may be gone.
            screens().firstOrNull { it.intersection(at).run { width >= 120 && height >= 80 } }?.let {
                screen = it
                position = WindowPosition(at.x.coerceIn(it.x, maxOf(it.x, it.x + it.width - at.width)).dp, at.y.coerceIn(it.y, maxOf(it.y, it.y + it.height - at.height)).dp)
            }
            size = DpSize(at.width.dp, at.height.dp)
        }
        size = fitted(size, screen)
    }

    val state = WindowState(placement(), position = position, size = size)

    private fun placement() = if (fullscreen) WindowPlacement.Fullscreen else if (maximized) WindowPlacement.Maximized else WindowPlacement.Floating

    /** A part of the screen: [width] and [height] from 0 to 1. */
    fun resize(width: Float, height: Float) {
        val screen = bounds()
        size = DpSize((screen.width * width).dp, (screen.height * height).dp)
        position = WindowPosition(Alignment.Center)
        maximized = false
        fullscreen = false
        state.placement = WindowPlacement.Floating
        state.size = size
        state.position = position
    }

    fun maximize() { fullscreen = false; maximized = true; state.placement = WindowPlacement.Maximized }

    @Composable
    fun Keep() {
        LaunchedEffect(fullscreen) {
            if ((state.placement == WindowPlacement.Fullscreen) == fullscreen) return@LaunchedEffect
            state.placement = placement()
            if (fullscreen || maximized) return@LaunchedEffect
            // Started full screen, the window has no size of its own to go back to but the screen's.
            delay(150)
            state.size = size
            state.position = position
        }
        LaunchedEffect(Unit) {
            // The system may nudge a window as it opens. Kept, that would shrink it a little on every start.
            delay(1000)
            var opened: Any? = Triple(state.size, state.position, state.placement)
            snapshotFlow { Triple(state.size, state.position, state.placement) }.collectLatest { (now, at, placement) ->
                delay(400)
                if (fullscreen || placement == WindowPlacement.Fullscreen || state.isMinimized) return@collectLatest
                if (Triple(now, at, placement) == opened) return@collectLatest
                opened = null
                maximized = placement == WindowPlacement.Maximized
                prefs.edit().putBoolean("$name.maximized", maximized).apply()
                if (maximized || !at.isSpecified || !now.isSpecified) return@collectLatest
                size = now
                position = at
                prefs.edit().putString(name, listOf(at.x, at.y, now.width, now.height).joinToString(" ") { it.value.toInt().toString() }).apply()
            }
        }
    }

    companion object {
        private fun screens(): List<Rectangle> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
        /** The main screen, less the taskbar. */
        fun bounds(): Rectangle = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        private fun fitted(size: DpSize, screen: Rectangle) =
            DpSize(size.width.coerceAtMost((screen.width * 0.94f).dp), size.height.coerceAtMost((screen.height * 0.94f).dp))

        private val prefs = AppFiles.context.getSharedPreferences("windows", Context.MODE_PRIVATE)
        var libraryFullscreen: Boolean
            get() = prefs.getBoolean("library.fullscreen", false)
            set(value) = prefs.edit().putBoolean("library.fullscreen", value).apply()
        var gamesFullscreen: Boolean
            get() = prefs.getBoolean("games.fullscreen", false)
            set(value) = prefs.edit().putBoolean("games.fullscreen", value).apply()
    }
}

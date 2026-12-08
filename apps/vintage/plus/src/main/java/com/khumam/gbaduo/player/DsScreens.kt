package com.khumam.gbaduo.player

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import com.khumam.gbaduo.emu.EmuThread
import com.khumam.gbaduo.emu.GameView
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.storage.GameSettings

/**
 * The DS's two screens on the player's screen. The game frame's view ([main]) shows the main DS screen, the
 * second frame's view ([second]) the other one, and [pip] the other one again, small, while the companion has
 * the second frame. Which DS screen is the main one is chosen per game and remembered ([MAIN_SCREEN_KEY]).
 *
 * The stylus: a finger on whichever view shows the bottom screen is the stylus at that point of the DS's
 * touch screen, wherever that view is.
 */
class DsScreens(context: Context) {
    var main: GameView? = null
    val second = GameView(context).apply { preserveEGLContextOnPause = true }
    val pip = GameView(context).apply { preserveEGLContextOnPause = true }

    /** The running game; set once it exists. */
    var emu: EmuThread? = null

    /** This game's settings, where its main screen is kept. */
    var settings: GameSettings? = null

    /** Every view that draws a DS screen. */
    val all: List<GameView> get() = listOfNotNull(main, second, pip)

    /** The views besides [main], which follow its picture settings (shader, colours, scaling). */
    val extras: List<GameView> get() = listOf(second, pip)

    private var stylusView: GameView? = null

    /** Which DS screen the game frame shows now. */
    val mainScreen: Int get() = emu?.mainScreen ?: NativeCore.TOP_SCREEN

    /** Puts the other DS screen in the game frame, and remembers it for this game. */
    fun swapMain() {
        val emu = emu ?: return
        liftStylus()
        val next = 1 - emu.mainScreen
        emu.mainScreen = next
        settings?.put(MAIN_SCREEN_KEY, if (next == NativeCore.BOTTOM_SCREEN) BOTTOM else TOP)
    }

    /** Puts DS screen [screen] in the game frame (the other in the second frame), and remembers it for this game. */
    fun setMain(screen: Int) {
        val emu = emu ?: return
        if (emu.mainScreen == screen) return
        liftStylus()
        emu.mainScreen = screen
        settings?.put(MAIN_SCREEN_KEY, if (screen == NativeCore.BOTTOM_SCREEN) BOTTOM else TOP)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachStylus() {
        all.forEach { view -> view.setOnTouchListener { v, event -> touch(v as GameView, event) } }
    }

    /** Whether [view] shows the DS's bottom (touch) screen now. */
    private fun showsBottom(view: GameView): Boolean =
        if (view === main) mainScreen == NativeCore.BOTTOM_SCREEN else mainScreen == NativeCore.TOP_SCREEN

    private fun touch(view: GameView, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!showsBottom(view)) return false
                val point = view.pictureFraction(event.x, event.y) ?: return false
                if (point.x !in 0f..1f || point.y !in 0f..1f) return false
                stylusView = view
                press(point.x, point.y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (stylusView !== view) return false
                // A drag that leaves the picture stays on its edge, as a stylus at the screen's rim would.
                val point = view.pictureFraction(event.x, event.y) ?: return true
                press(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (stylusView !== view) return false
                liftStylus()
                return true
            }
        }
        return stylusView === view
    }

    private fun press(fx: Float, fy: Float) {
        val x = (fx * com.khumam.gbaduo.emu.Console.NDS.frameWidth).toInt().coerceIn(0, com.khumam.gbaduo.emu.Console.NDS.frameWidth - 1)
        val y = (fy * com.khumam.gbaduo.emu.Console.NDS.frameHeight).toInt().coerceIn(0, com.khumam.gbaduo.emu.Console.NDS.frameHeight - 1)
        NativeCore.setTouch(x, y, true)
    }

    fun liftStylus() {
        stylusView = null
        NativeCore.setTouch(0, 0, false)
    }

    fun onPause() = extras.forEach { it.onPause() }

    fun onResume() = extras.forEach { it.onResume() }

    companion object {
        /** A game's main screen in its settings: [TOP] or [BOTTOM]. */
        const val MAIN_SCREEN_KEY = "ds_main_screen"
        const val TOP = "top"
        const val BOTTOM = "bottom"

        /**
         * Games played mostly on the touch screen start with it as the main screen until the player picks:
         * The Legend of Zelda: Phantom Hourglass and Spirit Tracks, Kirby: Canvas Curse.
         */
        private val TOUCH_FIRST = listOf("AZE", "BKI", "ATK")

        /** The DS screen to show in the game frame for this game: the player's choice, else its usual one. */
        fun mainScreenFor(settings: GameSettings, gameCode: String): Int = when (settings.getString(MAIN_SCREEN_KEY)) {
            BOTTOM -> NativeCore.BOTTOM_SCREEN
            TOP -> NativeCore.TOP_SCREEN
            else -> if (TOUCH_FIRST.any { gameCode.startsWith(it) }) NativeCore.BOTTOM_SCREEN else NativeCore.TOP_SCREEN
        }
    }
}

package com.khumam.gbaduo.player

import android.content.Context
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.player.singlescreen.SingleScreenLayout.ScreenMode
import com.khumam.gbaduo.player.singlescreen.SingleScreenPlayerHost

/**
 * The screen layouts a DS game can be played in, picked from a list (quick menu > Screen layout) instead of stepping
 * through the main screen, second screen and layout toggles. Each is which DS screen the game frame shows, whether
 * the second frame shows the companion pack or the other DS screen, and which frame comes first.
 */
internal enum class DsLayout(
    val label: String,
    val main: Int,
    val companion: Boolean,
    val mode: ScreenMode,
) {
    TOP_BOTTOM("Top screen + bottom screen", NativeCore.TOP_SCREEN, false, ScreenMode.GAME_FIRST),
    BOTTOM_TOP("Bottom screen + top screen", NativeCore.TOP_SCREEN, false, ScreenMode.COMPANION_FIRST),
    TOP_COMPANION("Top screen + companion", NativeCore.TOP_SCREEN, true, ScreenMode.GAME_FIRST),
    BOTTOM_COMPANION("Bottom screen + companion", NativeCore.BOTTOM_SCREEN, true, ScreenMode.GAME_FIRST),
    COMPANION_TOP("Companion + top screen", NativeCore.TOP_SCREEN, true, ScreenMode.COMPANION_FIRST),
    COMPANION_BOTTOM("Companion + bottom screen", NativeCore.BOTTOM_SCREEN, true, ScreenMode.COMPANION_FIRST),
    TOP_ONLY("Top screen only", NativeCore.TOP_SCREEN, false, ScreenMode.GAME_ONLY),
    BOTTOM_ONLY("Bottom screen only", NativeCore.BOTTOM_SCREEN, false, ScreenMode.GAME_ONLY),
    ;

    companion object {
        /** The layouts on offer: the companion ones only while a pack is running. */
        fun offered(host: SingleScreenPlayerHost): List<DsLayout> =
            entries.filter { !it.companion || host.companionPackShowing }

        /** The layout showing now, or null when the screens are in an arrangement the list doesn't name. */
        fun current(host: SingleScreenPlayerHost, mainScreen: Int): DsLayout? {
            val mode = host.screenMode
            val companion = host.companionShowing && mode != ScreenMode.GAME_ONLY
            if (!companion && mode != ScreenMode.GAME_ONLY) {
                // Both DS screens: named by the one that comes first, whichever frame it is in.
                val first = if (mode == ScreenMode.GAME_FIRST) mainScreen else 1 - mainScreen
                return if (first == NativeCore.TOP_SCREEN) TOP_BOTTOM else BOTTOM_TOP
            }
            return entries.firstOrNull { it.mode == mode && it.companion == companion && it.main == mainScreen }
        }

        fun apply(layout: DsLayout, host: SingleScreenPlayerHost, screens: DsScreens) {
            screens.setMain(layout.main)
            host.setScreenMode(layout.mode)
            host.setCompanionShowing(layout.companion)
        }

        /** The list as a menu; [onClosed] runs once the player picks one or backs out. */
        fun showMenu(context: Context, host: SingleScreenPlayerHost, screens: DsScreens, onClosed: () -> Unit) {
            val now = current(host, screens.mainScreen)
            val layouts = offered(host)
            val rows = layouts.map { layout ->
                (if (layout == now) "▶ ${layout.label}" else layout.label) to { apply(layout, host, screens); onClosed() }
            } + ("Back" to onClosed)
            PixelMenuDialog(context, "Screen layout", rows, focusIndex = layouts.indexOf(now).coerceAtLeast(0))
                .apply { setOnCancelListener { onClosed() } }
                .show()
        }
    }
}

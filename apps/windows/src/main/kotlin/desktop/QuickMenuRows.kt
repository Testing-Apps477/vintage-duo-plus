package desktop

import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.player.QuickMenuItem
import com.khumam.gbaduo.player.QuickMenuItem.*
import com.khumam.gbaduo.player.QuickMenuItems

/** A row of the menu in a game that can be hidden, or two of the phone app's that are one here. */
private class QuickMenuRow(val label: String, vararg val items: QuickMenuItem)

/** What the menu in [console]'s games can have, in its order and by its names. A row added there belongs here too. */
private fun quickMenuRows(console: Console): List<QuickMenuRow> = listOf(
    QuickMenuRow("Companion or guide", COMPANION),
    QuickMenuRow("Second display", SECOND_DISPLAY),
    QuickMenuRow("Point with the controller", POINT),
    QuickMenuRow("Save state", SAVE_STATE),
    QuickMenuRow("Load state", LOAD_STATE),
    QuickMenuRow("Undo save state", UNDO_SAVE),
    QuickMenuRow("Undo load state", UNDO_LOAD),
    QuickMenuRow("Transfer saves", TRANSFER),
    QuickMenuRow("Rewind", REWIND),
    QuickMenuRow("DS screens", SCREEN_LAYOUT),
    QuickMenuRow(performanceRow(console), PERFORMANCE),
    QuickMenuRow("Picture and shader", PICTURE),
    QuickMenuRow("Shader, in Picture", SHADER),
    QuickMenuRow("Tilt-shift blur, in Picture", TILT),
    QuickMenuRow("Integer scaling, in Picture", SCALING),
    QuickMenuRow("Widescreen", WIDESCREEN),
    QuickMenuRow("Wide view", WIDE_VIEW),
    QuickMenuRow("60 fps", SIXTY_FPS),
    QuickMenuRow("Swap disc", SWAP_DISC),
    QuickMenuRow("Speed and rewind", GAME_SPEED, FF_SPEED),
    QuickMenuRow("Cheats", CHEATS),
    QuickMenuRow("RetroAchievements", ACHIEVEMENTS),
    QuickMenuRow("Export achievement rules", ACHIEVEMENT_RULES),
    QuickMenuRow("Controller and hotkeys", CONTROLS),
    QuickMenuRow("Window and full screen", WINDOW),
    QuickMenuRow("Choose what this menu shows", CUSTOMIZE),
    QuickMenuRow("Restart game", RESTART),
).filter { row -> row.items.all { it.isOn(console) } && (SCREEN_LAYOUT !in row.items || console == Console.NDS) }

/** The name of the console's own picture settings in the menu. */
fun performanceRow(console: Console) = when (console) {
    Console.NDS -> "DS picture"
    Console.PSX -> "PS1 picture and emulator"
    Console.N64 -> "N64 graphics"
    else -> "${console.label} picture and performance"
}

private fun shown(console: Console, row: QuickMenuRow) = row.items.any { QuickMenuItems.shown(AppFiles.context, console, it) }

/** How many rows are hidden in [console]'s games. */
fun hiddenRows(console: Console): Int = quickMenuRows(console).count { !shown(console, it) }

/** Shows and hides the rows for one console, from the settings and from the menu itself. */
fun quickMenuPage(console: Console, open: (MenuPage) -> Unit, back: () -> Unit, at: Int = 0): Unit =
    open(MenuPage("Quick menu: ${QuickMenuItems.name(console)}", quickMenuRows(console).mapIndexed { i, row ->
        val shown = shown(console, row)
        "${if (shown) "Shown" else "Hidden"}: ${row.label}" to {
            QuickMenuItems.setShown(AppFiles.context, console, row.items.toList(), !shown)
            quickMenuPage(console, open, back, i)
        }
    } + listOf("Show everything" to { QuickMenuItems.reset(AppFiles.context, console); quickMenuPage(console, open, back) }, "Done" to back),
        at, back, "For ${QuickMenuItems.name(console)} games. Resume and Exit always show, and some rows only when a game has a use for them."))

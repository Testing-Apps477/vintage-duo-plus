package desktop

import java.io.File
import java.util.Locale

/** The room games' save states take on the disk. Only states: a game's own save (game.sav) and its settings are in the same folder and stay. */
object StateStorage {
    class Used(val folder: File, val states: Int, val bytes: Long)

    /** state-3.state with its picture (.png) and achievement progress (.ra), or one that was cut short (.part). */
    private val STATE = Regex("""state-.+\.state(\.\w+)*""")
    private val GAME_FOLDER = Regex("[0-9a-f]{8}")

    private fun files(folder: File) = folder.listFiles().orEmpty().filter { it.isFile && STATE.matches(it.name) }

    fun of(folder: File): Used = files(folder).let { files -> Used(folder, files.count { it.name.endsWith(".state") }, files.sumOf { it.length() }) }

    /** Every game with save states, the biggest first, also those no longer in the library. */
    fun all(saves: File = AppFiles.saves): List<Used> = saves.listFiles().orEmpty()
        .filter { it.isDirectory && GAME_FOLDER.matches(it.name) }.map(::of).filter { it.bytes > 0 }.sortedByDescending { it.bytes }

    /** False when some couldn't be deleted. */
    fun delete(folder: File): Boolean = files(folder).map { it.delete() }.all { it }

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
        bytes > 0 -> "${(bytes + 999) / 1000} KB"
        else -> "none"
    }
}

/** The library's pages about that room: every game's, and deleting one game's. */
class StateStoragePages(private val open: (MenuPage?) -> Unit, private val say: (String) -> Unit, private val games: () -> List<Game>, private val work: Work) {
    fun interface Work { fun run(action: () -> () -> Unit) }

    fun show(row: Int = 0) {
        var left = false
        val close = { left = true; open(null) }
        open(MenuPage(TITLE, listOf("Cancel" to close), back = close, text = "Looking at your save states…"))
        work.run {
            val titles = games().associate { AppFiles.saveFolder(it.crc32).name to it.title }
            val past = Library.pastTitles()
            val all = StateStorage.all().map { it to (titles[it.folder.name] ?: "${past[it.folder.name] ?: it.folder.name} (not in the library)") };
            { if (!left) list(all, row) }
        }
    }

    private fun list(all: List<Pair<StateStorage.Used, String>>, row: Int): Unit = open(MenuPage(TITLE,
        all.mapIndexed { i, (used, title) -> "${StateStorage.size(used.bytes)}: $title" to { ask(used, title, { list(all, i) }) { show(i) } } } + ("Close" to { open(null) }),
        row, { open(null) },
        if (all.isEmpty()) "No game has save states." else "${StateStorage.size(all.sumOf { it.first.bytes })} in all. Pick a game to delete its save states."))

    /** Asks before it deletes: there is no way back. */
    fun ask(used: StateStorage.Used, title: String, back: () -> Unit, then: () -> Unit): Unit = open(MenuPage("Delete save states?", listOf(
        "Keep them" to back,
        "Delete ${if (used.states == 1) "1 save state" else "${used.states} save states"} (${StateStorage.size(used.bytes)})" to { delete(used, title, then) }), back = back,
        text = "$title\n\nThis also deletes where you last left the game (Auto save), and can't be undone. The saves you made inside the game itself stay."))

    private fun delete(used: StateStorage.Used, title: String, then: () -> Unit) = work.run {
        // A game that is open would save its state again when it's left.
        val playing = Updates.inUse()
        val all = !playing && StateStorage.delete(used.folder);
        {
            say(when {
                playing -> "Close your game and any other window of the app first."
                all -> "Deleted the save states of $title. ${StateStorage.size(used.bytes)} freed."
                else -> "Some save states of $title couldn't be deleted."
            })
            then()
        }
    }

    private companion object { const val TITLE = "Save states" }
}

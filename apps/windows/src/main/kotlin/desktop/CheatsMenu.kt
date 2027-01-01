package desktop

import com.khumam.gbaduo.cheats.Cheat
import com.khumam.gbaduo.cheats.CheatList
import com.khumam.gbaduo.cheats.CheatSession
import com.khumam.gbaduo.cheats.CheatStore
import com.khumam.gbaduo.cheats.ChtFile
import com.khumam.gbaduo.cheats.RetroArchCheatMatch
import com.khumam.gbaduo.cheats.RetroArchCheats
import com.khumam.gbaduo.emu.Console
import java.io.File
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.math.abs

/** The game's cheats as menu pages: on and off, typed in, from a .cht file, or from RetroArch's list. */
class CheatsMenu(private val game: Game, private val store: CheatStore, private val session: CheatSession,
                 private val open: (MenuPage?) -> Unit, private val say: (String) -> Unit, private val onBack: () -> Unit) {
    private var list = store.load()
    private val retroArch = RetroArchCheats(Console.current.retroArchCheatFolder, Console.current.label, File(AppFiles.home, "cache"))

    fun show(focus: Long? = null, row: Int = 0) {
        val rows = ArrayList<Pair<String, () -> Unit>>()
        rows += "Download from RetroArch" to ::download
        rows += "Load a .cht file" to { pickFile("Choose a cheat file (.cht)") { file -> load(file.readText(), file.name) } }
        rows += "Type one in" to { edit(null) }
        if (list.cheats.any { it.enabled }) rows += "Turn all off" to { change(list.allOff()); show() }
        if (!list.isEmpty) rows += "Favorite, move, edit or remove" to { manage() }
        val first = rows.size
        for (cheat in list.cheats) {
            val state = if (cheat.enabled) "ON " else "OFF"
            val bad = if (cheat.enabled && cheat.id in session.rejected) "  (this code wasn't recognised)" else ""
            rows += "$state  ${label(cheat)}$bad" to { change(list.toggle(cheat.id)); show(cheat.id) }
        }
        val at = focus?.let { id -> list.cheats.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(first) } ?: row
        fun cheatAt(row: Int) = list.cheats.getOrNull(row - first)?.id
        open(MenuPage("Cheats", rows, at, onBack, if (list.isEmpty) "No cheats yet." else help(),
            more = { cheatAt(it)?.let { id -> one(id) { show(id) } } },
            star = { cheatAt(it)?.let { id -> change(list.toggleFavorite(id)); show(id) } },
            on = list.cheats.indices.filter { list.cheats[it].enabled }.mapTo(HashSet()) { it + first }))
    }

    private fun help() = when (LastUsed.now) {
        LastUsed.CONTROLLER -> "On a cheat: A turns it on or off, Y makes it a favorite, X has the rest."
        LastUsed.MOUSE -> "Right-click a cheat to favorite, move, edit or remove it."
        else -> null
    }

    private fun label(cheat: Cheat) = (if (cheat.favorite) "★ " else "") + cheat.description

    private fun manage(focus: Long? = null): Unit = open(MenuPage("Which cheat?", list.cheats.map { cheat -> label(cheat) to { one(cheat.id) { manage(cheat.id) } } } +
        ("Remove all" to { change(list.clear()); show() }), list.cheats.indexOfFirst { it.id == focus }.coerceAtLeast(0), back = { show() }))

    /** What can be done with one cheat. [back] returns to the list it was picked in. */
    private fun one(id: Long, row: Int = 0, back: () -> Unit) {
        val cheat = list[id] ?: return show()
        val group = list.cheats.filter { it.favorite == cheat.favorite }
        val rows = ArrayList<Pair<String, () -> Unit>>()
        rows += (if (cheat.favorite) "Remove from favorites" else "Add to favorites") to { change(list.toggleFavorite(id)); back() }
        if (group.size > 1) rows += "Move" to { move(cheat, group, back) }
        rows += "Edit name and code" to { edit(id) }
        rows += "Remove from the list" to { remove(id) }
        open(MenuPage(label(cheat), rows, row, back, cheat.code))
    }

    /** Picks the place among the favorites, or among the rest: the cheat takes the place of the one picked. */
    private fun move(cheat: Cheat, group: List<Cheat>, back: () -> Unit) {
        val from = group.indexOf(cheat)
        open(MenuPage("Move ${cheat.description}", group.mapIndexed { to, other -> "${to + 1}.  ${label(other)}${if (to == from) "  (here now)" else ""}" to {
            var next = list
            repeat(abs(to - from)) { next = next.move(cheat.id, if (to > from) 1 else -1) }
            change(next)
            back()
        } }, from, { one(cheat.id, 1, back) }, "Pick its new place" + (if (cheat.favorite) " among the favorites." else if (list.cheats.any { it.favorite }) ". Favorites stay above." else ".")))
    }

    /** The cursor goes to the cheat that took its place, or the last one. */
    private fun remove(id: Long) {
        val at = list.cheats.indexOfFirst { it.id == id }
        change(list.remove(id))
        show(list.cheats.getOrNull(at.coerceAtMost(list.cheats.size - 1))?.id)
    }

    private fun edit(id: Long?) {
        val cheat = id?.let { list[it] }
        val name = MenuField("Name", cheat?.description.orEmpty())
        val code = MenuField("Code (several with + between them)", cheat?.code.orEmpty())
        open(MenuPage(if (cheat == null) "New cheat" else "Edit cheat", listOf("Save" to {
            if (code.value.isNotBlank()) {
                val title = name.value.ifBlank { "Cheat" }
                change(if (cheat == null) list.addManual(title, code.value.trim()).first else list.edit(cheat.id, title, code.value.trim()))
            }
            show(id)
        }, "Cancel" to { show(id) }), back = { show(id) }, fields = listOf(name, code)))
    }

    /** A file's cheats go straight into an empty list. Otherwise it asks whether to add them or replace what is there. */
    private fun load(text: String, name: String) {
        val found = ChtFile.parse(text).entries
        if (found.isEmpty()) { say("$name has no cheats that can be used here."); return show() }
        if (list.isEmpty) return take(found, replace = false)
        val have = list.cheats.size
        open(MenuPage(if (found.size == 1) "Load 1 cheat" else "Load ${found.size} cheats", listOf(
            "Add to the list (keep my $have)" to { take(found, replace = false) },
            "Replace the list (remove my $have)" to { take(found, replace = true) },
            "Cancel" to { show() },
        ), back = { show() }, text = name))
    }

    private fun take(found: List<ChtFile.Entry>, replace: Boolean) {
        val before = list.cheats.mapTo(HashSet()) { it.id }
        val (next, added) = if (replace) list.replaceAll(found) else list.addAll(found)
        change(next)
        val cheats = if (added == 1) "1 cheat" else "$added cheats"
        val twice = found.size - added
        say(when {
            added == 0 -> "Those cheats are all in the list already."
            replace -> "Replaced the list with $cheats. Turn on the ones you want."
            else -> "$cheats added${if (twice > 0) ", $twice left out as already there" else ""}. Turn on the ones you want."
        })
        show(next.cheats.firstOrNull { it.id !in before }?.id)
    }

    private fun download() {
        open(MenuPage("Cheats", emptyList(), back = { show() }, text = "Looking for cheats for ${game.title}…"))
        background({ retroArch.list() }) { files ->
            val best = RetroArchCheatMatch.best(files, listOf(game.file.name, game.title))
            if (best.isEmpty()) { say("RetroArch has no cheats for ${game.title}."); show() }
            else open(MenuPage("Cheats from RetroArch", best.map { name ->
                RetroArchCheatMatch.label(name) to { background({ retroArch.download(name) }) { load(it, name) } }
            }, back = { show() }))
        }
    }

    private fun <T> background(work: () -> T, done: (T) -> Unit) = thread(isDaemon = true) {
        val result = runCatching(work)
        SwingUtilities.invokeLater {
            result.onSuccess(done).onFailure { say("Couldn't reach RetroArch's cheats. Check your connection."); show() }
        }
    }.let { }

    private fun change(next: CheatList) {
        val changed = next.active() != list.active()
        list = next
        store.save(next)
        if (changed) session.request(next.active())
    }
}

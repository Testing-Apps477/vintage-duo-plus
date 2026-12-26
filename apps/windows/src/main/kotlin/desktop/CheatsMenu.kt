package desktop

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
        val first = rows.size
        for (cheat in list.cheats) {
            val state = if (cheat.enabled) "ON " else "OFF"
            val bad = if (cheat.enabled && cheat.id in session.rejected) "  (this code wasn't recognised)" else ""
            rows += "$state  ${cheat.description}$bad" to { change(list.toggle(cheat.id)); show(cheat.id) }
        }
        if (!list.isEmpty) rows += "Change or remove a cheat" to ::manage
        val at = focus?.let { id -> list.cheats.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(first) } ?: row
        open(MenuPage("Cheats", rows, at, onBack, if (list.isEmpty) "No cheats yet." else null))
    }

    private fun manage() = open(MenuPage("Change or remove", list.cheats.map { cheat -> cheat.description to { one(cheat.id) } } +
        ("Remove all" to { change(list.clear()); show() }), back = { show() }))

    private fun one(id: Long) {
        val cheat = list[id] ?: return show()
        open(MenuPage(cheat.description, listOf(
            "Edit name and code" to { edit(id) },
            "Remove" to { change(list.remove(id)); show() },
        ), back = ::manage, text = cheat.code))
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
            show()
        }, "Cancel" to { show() }), back = { show() }, fields = listOf(name, code)))
    }

    private fun load(text: String, name: String) {
        val found = ChtFile.parse(text)
        if (found.isEmpty) say("$name has no cheats in it.")
        else {
            val (next, added) = list.addAll(found.entries)
            change(next)
            say("$added cheats added. Turn on the ones you want.")
        }
        show()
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

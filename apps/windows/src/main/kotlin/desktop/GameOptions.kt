package desktop

import java.awt.Desktop
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import com.khumam.gbaduo.companion.CatalogPack
import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.companion.PackCatalog

/** The library's pages about one game: which companion pack it uses, its cover and its saves. */
class GameOptions(private val open: (MenuPage?) -> Unit, private val say: (String) -> Unit, private val packsChanged: () -> Unit, private val games: () -> List<Game>) {

    private val states = StateStoragePages(open, say, games) { action -> work(action) { it() } }

    /** Every game's save states, by size. */
    fun allStates() = states.show()

    fun show(game: Game): Unit = open(MenuPage(game.title, listOfNotNull(
        "Companion pack: ${game.pack()?.name ?: "none"}" to { pack(game) },
        "Find its cover" to { say("Looking for a cover…"); work({ Covers.find(game) }) { say(if (it) "Found one." else "No cover by that name. Pick a picture yourself.") }; open(null) },
        "Use a picture of your own" to { open(null); pickFile("Choose a cover picture") { if (!Covers.set(game, it.readBytes())) say("That file isn't a picture.") } },
        ("Remove its cover" to { Covers.remove(game); open(null) }).takeIf { Covers.has(game) },
        states(game),
        "Open its saves" to { open(null); runCatching { Desktop.getDesktop().open(AppFiles.saveFolder(game.crc32).apply { mkdirs() }) } },
        "Close" to { open(null) }), back = { open(null) }))

    private fun states(game: Game): Pair<String, () -> Unit>? {
        val used = StateStorage.of(AppFiles.saveFolder(game.crc32))
        if (used.bytes == 0L) return null
        return "Delete its save states: ${StateStorage.size(used.bytes)}" to { states.ask(used, game.title, { show(game) }) { show(game) } }
    }

    /** Every installed pack that could go with the game, and what the web has for it. */
    fun pack(game: Game) {
        val picked = AppFiles.assignments.get(game.file.name)
        val made = Packs.matching(game)
        val related = Packs.related(game).filter { it !in made }
        val others = AppFiles.packs.list().filter { it !in made && it !in related }.sortedBy { it.name }
        fun choose(id: String?) { Packs.choose(game, id); packsChanged(); open(null) }
        val now = game.pack()?.id
        val rows = listOf((if (picked == null) "▶ " else "") + "Automatic" + (made.firstOrNull()?.let { ": ${it.name}" } ?: ": none yet") to { choose(null) }) +
            made.map { (if (picked != null && it.id == now) "▶ " else "") + "${it.name} ${it.version}" to { choose(it.id) } } +
            related.map { (if (it.id == now) "▶ " else "") + "${it.name} (for another region)" to { choose(it.id) } } +
            listOf("Look on the web" to { web(game) }) +
            ("Any other installed pack" to { others(game, others.map { it.name to it.id }) }).takeIf { others.isNotEmpty() }.let(::listOfNotNull) +
            listOf((if (picked == Packs.NONE) "▶ " else "") + "No companion for this game" to { choose(Packs.NONE) }, "Cancel" to { open(null) })
        open(MenuPage("Companion pack", rows, rows.indexOfFirst { it.first.startsWith("▶") }, { open(null) }, game.title))
    }

    private fun others(game: Game, packs: List<Pair<String, String>>) = open(MenuPage("Any other installed pack", packs.map { (name, id) -> name to { Packs.choose(game, id); packsChanged(); open(null) } },
        back = { pack(game) }, text = "For a changed or translated version of a game. A pack made for a different game shows nonsense."))

    private fun web(game: Game) {
        var left = false
        open(MenuPage("Companion pack", listOf("Cancel" to { left = true; pack(game) }), back = { left = true; pack(game) }, text = "Looking on the web…"))
        work(Packs::catalog) { found ->
            if (left) return@work
            when (found) {
                is Fetch.Failed -> { say("The web list: " + Packs.why(found)); pack(game) }
                is Fetch.Ok -> {
                    val exact = PackCatalog.forGame(found.value, game.gameCode, game.crc32)
                    val list = exact.ifEmpty { PackCatalog.relatedTo(found.value, game.gameCode) }
                    open(MenuPage("Companion pack", list.map { "${it.title} ${it.version}" to { install(game, it) } } + ("Back" to { pack(game) }), back = { pack(game) },
                        text = when { list.isEmpty() -> "The web has no pack for ${game.title} yet."; exact.isEmpty() -> "None for this version of the game, but these are for another region of it."; else -> null }))
                }
            }
        }
    }

    private fun install(game: Game, pack: CatalogPack) {
        open(MenuPage("Companion pack", listOf("Hide" to { open(null) }), back = { open(null) }, text = "Installing ${pack.title}…"))
        work({ Packs.install(pack) }) { (ok, text) ->
            say(text)
            if (ok) Packs.choose(game, pack.id)
            packsChanged()
            open(null)
        }
    }

    private fun <T> work(action: () -> T, then: (T) -> Unit) {
        thread(isDaemon = true) {
            val result = runCatching(action)
            SwingUtilities.invokeLater { result.onSuccess(then).onFailure { say(it.message ?: "That didn't work."); open(null) } }
        }
    }
}

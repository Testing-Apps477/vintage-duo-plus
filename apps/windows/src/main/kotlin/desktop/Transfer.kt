package desktop

import android.content.Context
import com.khumam.gbaduo.transfer.SaveSummary
import com.khumam.gbaduo.transfer.TransferClient
import com.khumam.gbaduo.transfer.TransferGame
import com.khumam.gbaduo.transfer.TransferProblem
import com.khumam.gbaduo.transfer.TransferWords
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * The menu's pages that copy the open game's saves from or to a phone or tablet, which waits with its own Transfer page
 * open. This PC always does the asking: Windows' firewall would have to be changed for it to be asked. UI thread.
 */
class TransferPages(
    private val game: Game, private val emulator: Emulator,
    private val menu: () -> MenuPage?, private val open: (MenuPage?) -> Unit, private val back: () -> Unit,
    private val picture: () -> ByteArray?,
    /** Closes the game and starts it again, which then says this. */
    private val startAgain: (String) -> Unit,
) {
    private val prefs = AppFiles.context.getSharedPreferences("transfer", Context.MODE_PRIVATE)
    private val about = TransferGame(game.platform.id, game.crc32, game.title, game.gameCode)
    private val client by lazy {
        val key = prefs.getString("key", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("key", it).apply() }
        TransferClient(System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() } ?: "PC", key)
    }

    /** A device by the address it was found at or typed with the last time. */
    private var last: String?
        get() = prefs.getString("last", null)
        set(value) = prefs.edit().putString("last", value).apply()

    /** The page that is looking for devices, or that waits for something. Another in its place means the player went on. */
    private var page: MenuPage? = null
    private fun show(next: MenuPage) { page = next; open(next) }
    private fun isOpen(at: MenuPage?) = at != null && page === at && menu() === at

    fun show() = list(emptyList(), 0)

    private fun list(found: List<TransferClient.Found>, row: Int) {
        val next = MenuPage(TITLE, found.map { "► ${it.name}" to { ask(it.name, it.address) } } +
            listOf("Type its address" to ::type, "Back" to back), row, back,
            TransferWords.HOW + if (found.isEmpty()) "\n\nLooking for it…" else "\n\nPick the device:")
        show(next)
        thread(isDaemon = true) {
            // Again and again until there is something new to show or the page is left.
            while (true) {
                val now = runCatching { client.find(also = last?.let(TransferClient::address)) }.getOrDefault(emptyList())
                val same = now.map { it.address } == found.map { it.address }
                var on = false
                SwingUtilities.invokeAndWait {
                    if (isOpen(next)) { if (same) on = true else list(now, if (found.isEmpty()) 0 else next.row.coerceAtMost(now.size + 1)) }
                }
                if (!on) break
                Thread.sleep(700)
            }
        }
    }

    private fun type() {
        val field = MenuField("Address", last.orEmpty())
        show(MenuPage(TITLE, listOf("Connect" to {
            val address = TransferClient.address(field.value)
            if (address == null) tell("That isn't an address. It looks like 192.168.1.20, and the other device's Transfer saves page shows it.", ::type) else ask("The other device", address)
        }, "Back" to { show() }), back = { show() }, text = "It is on the other device's Transfer saves page.", fields = listOf(field)))
    }

    private fun tell(text: String, then: () -> Unit = ::show) = show(MenuPage(TITLE, listOf("OK" to then), back = then, text = text))

    /** Does [action] off the UI thread with [text] on the screen, then [then]; says what went wrong. */
    private fun <T> work(text: String, action: ((String) -> Unit) -> T, leave: Boolean = true, then: (T) -> Unit) {
        // While saves are on their way there is no way out: it is short, and leaving would only hide how it ended.
        val waiting = MenuPage(TITLE, if (leave) listOf("Cancel" to { show() }) else emptyList(), back = { if (leave) show() }, text = text)
        show(waiting)
        var at = waiting
        thread(isDaemon = true) {
            val result = runCatching { action { more -> SwingUtilities.invokeLater {
                if (isOpen(at)) { at = MenuPage(TITLE, waiting.rows, back = waiting.back, text = "$text\n\n$more"); show(at) }
            } } }
            SwingUtilities.invokeLater {
                if (leave && !isOpen(at)) return@invokeLater
                result.onSuccess(then).onFailure { tell((it as? TransferProblem)?.message ?: "The transfer didn't work (${it.message ?: it.javaClass.simpleName}).") }
            }
        }
    }

    /** What this PC has, with what the paused game hasn't written yet. */
    private fun own(picture: ByteArray?): SaveSummary {
        val written = CountDownLatch(1)
        emulator.writeSaves(picture) { written.countDown() }
        if (!written.await(20, TimeUnit.SECONDS)) throw TransferProblem("The game didn't write its save. Try again.")
        return emulator.saveFiles.summary()
    }

    private fun ask(name: String, to: InetSocketAddress) {
        val now = picture()
        work("Asking $name…\n\nThe first time, tap Allow on its screen.", { client.info(to, about) to own(now) }) { (there, here) ->
            last = to.address.hostAddress + ":" + to.port
            choose(to, there, here)
        }
    }

    private fun choose(to: InetSocketAddress, there: TransferClient.Info, here: SaveSummary) {
        val name = there.name
        val again = { choose(to, there, here) }
        show(MenuPage(TITLE, listOf(
            "Get the saves from $name" to {
                if (there.has.isEmpty) tell(TransferWords.nothing(name), again)
                else confirm(name, there.has, HERE, here, again) { get(name, to) }
            },
            "Send this PC's saves to $name" to {
                if (here.isEmpty) tell("This PC has no saves for this game yet.", again)
                else confirm(HERE, here, name, there.has, again) { put(name, to) }
            },
            "Back" to { show() }), back = { show() }, text = "${game.title}\n\n${TransferWords.has(name, there.has)}\n\n${TransferWords.has(HERE, here)}"))
    }

    /** The warning, and a second one when newer saves would be lost. Both start on the row that changes nothing. */
    private fun confirm(source: String, from: SaveSummary, target: String, to: SaveSummary, no: () -> Unit, yes: () -> Unit) {
        val older = TransferWords.older(source, from, target, to)
        val second = { show(MenuPage(TransferWords.OLDER_TITLE, listOf("Keep the newer ones" to no, "Replace them anyway" to yes), 0, no, older)) }
        show(MenuPage(TransferWords.warningTitle(target), listOf("Cancel" to no, "Replace them" to if (older != null) second else yes), 0, no,
            TransferWords.warning(source, from, target, to)))
    }

    private fun progress(tell: (String) -> Unit): (Long) -> Unit {
        var said = 0L
        return { bytes ->
            val now = System.nanoTime()
            if (now - said > 500_000_000) { said = now; tell(StateStorage.size(bytes)) }
        }
    }

    private fun get(name: String, to: InetSocketAddress) = work("Getting the saves from $name…", { tell ->
        val files = emulator.saveFiles
        val received = client.get(to, about, files, progress(tell))
        // All of them are here and whole: only now does anything of this PC's go.
        if (!emulator.endUnsaved()) { files.discard(); throw TransferProblem("The game couldn't be closed, so nothing was replaced.") }
        val emulatorNote = TransferWords.otherEmulator(received.names, emulator.stateEmulator, HERE)
        runCatching { files.replace(received) }.fold(
            { "The saves of $name are here now." + (emulatorNote?.let { " $it" } ?: if (emulator.usedSlots().isEmpty()) "" else " Its save states are under Load state.") },
            { "The saves couldn't be replaced, so this PC still has its own (${it.message})." })
    }, leave = false) { startAgain(it) }

    private fun put(name: String, to: InetSocketAddress) = work("Sending the saves to $name…", { tell ->
        client.put(to, about, emulator.saveFiles, progress(tell))
        TransferWords.otherEmulator(emulator.saveFiles.files().keys, null, name)
    }, leave = false) { note -> tell("$name has this PC's saves now." + (note?.let { "\n\n$it" } ?: ""), back) }

    private companion object {
        const val TITLE = "Transfer saves"
        const val HERE = "this PC"
    }
}

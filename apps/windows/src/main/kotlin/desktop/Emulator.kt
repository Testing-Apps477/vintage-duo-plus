package desktop

import com.khumam.gbaduo.companion.CompanionSnapshot
import com.khumam.gbaduo.companion.LuaScript
import com.khumam.gbaduo.companion.NativeCoreMemoryReader
import com.khumam.gbaduo.companion.PackManifest
import com.khumam.gbaduo.companion.RetainedScriptSnapshot
import com.khumam.gbaduo.companion.RomVersion
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.library.RomArchive
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/** One finished picture: RGBA8888, rows packed. */
class Picture(val width: Int, val height: Int, val pixels: ByteArray)

/**
 * Runs the game and its pack's script on a thread of its own: every NativeCore call that touches the core happens there,
 * between frames. The desktop counterpart of the phone app's EmuThread.
 */
class Emulator(
    private val game: Game,
    private val pack: PackManifest?,
    private val onPicture: (Picture) -> Unit,
    private val onSnapshot: (Map<String, Any?>) -> Unit,
    private val onActionResult: (Any) -> Unit,
    private val onFailed: (String) -> Unit,
) : Thread("emulator") {

    @Volatile var keys = 0
    @Volatile var paused = false
    @Volatile var fastForward = false
    /** The controller's share of the two above. */
    @Volatile var padKeys = 0
    @Volatile var padFastForward = false
    @Volatile var ending = false

    private val requests = ConcurrentLinkedQueue<() -> Unit>()
    private val calls = ConcurrentLinkedQueue<Pair<String, List<Any?>>>()
    @Volatile private var ui: Map<String, Any?> = emptyMap()
    @Volatile private var uiChanged = false
    @Volatile private var snapshotWanted = true

    private val folder = AppFiles.saveFolder(game.crc32)
    private val retained = RetainedScriptSnapshot()
    private var scriptActive = false
    private var unsupported: String? = null
    private var framesSinceSnapshot = 0

    init { isDaemon = true }

    fun setUi(state: Map<String, Any?>) { ui = state; uiChanged = true; snapshotWanted = true }
    fun call(name: String, args: List<Any?>) { calls += name to args; snapshotWanted = true }

    fun saveState(slot: Int, done: (Boolean) -> Unit) = request { done(NativeCore.saveState(statePath(slot))) }
    fun loadState(slot: Int, done: (Boolean) -> Unit) = request {
        val ok = File(statePath(slot)).isFile && NativeCore.loadState(statePath(slot))
        if (ok) { retained.clear(); snapshotWanted = true; showNext = true }
        done(ok)
    }
    fun restart() = request { NativeCore.reset(); retained.clear() }
    fun stateTime(slot: Int): Long = File(statePath(slot)).lastModified()

    @Volatile private var showNext = false

    private fun request(action: () -> Unit) { requests += action }

    // The cores split paths at '/', which Windows takes as well.
    private fun path(name: String) = File(folder, name).absolutePath.replace('\\', '/')
    private fun statePath(slot: Int) = path("state-$slot.state")

    override fun run() {
        try {
            val rom = game.file.inputStream().buffered().use { RomArchive.readRom(game.file.name, it) }
            folder.mkdirs()
            if (rom == null || !NativeCore.load(rom.bytes, path("game.sav"))) {
                onFailed("This game couldn't be started.")
                return
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            onFailed("This game couldn't be started: ${e.message}")
            return
        }
        val speaker = Speaker()
        try {
            loadScript()
            play(speaker)
        } finally {
            speaker.close()
            LuaScript.unload()
            NativeCore.unload() // writes the save
        }
    }

    private fun play(speaker: Speaker) {
        val frameNanos = NativeCore.frameRate().takeIf { it in 30.0..120.0 }?.let { (1e9 / it).toLong() } ?: 16_743_000L
        var next = System.nanoTime()
        var silent = false
        while (!ending) {
            while (true) (requests.poll() ?: break)()
            if (paused && !showNext) {
                if (!silent) { speaker.pause(); silent = true }
                if (snapshotWanted) companion()
                sleep(12)
                next = System.nanoTime()
                continue
            }
            showNext = false
            if (silent) { speaker.resume(); silent = false }
            val fast = fastForward || padFastForward
            repeat(if (fast) FAST_FORWARD else 1) {
                NativeCore.runFrame(keys or padKeys)
                speaker.pump(play = !fast || it == 0)
                companion()
            }
            picture()?.let(onPicture)
            next += frameNanos
            val wait = next - System.nanoTime()
            if (wait > 0) sleepUntil(next) else if (wait < -frameNanos * 5) next = System.nanoTime()
        }
    }

    /** Windows' sleep is only good to a millisecond or two: sleep short of the time, then watch the clock. */
    private fun sleepUntil(time: Long) {
        while (true) {
            val left = time - System.nanoTime()
            if (left <= 0) return
            if (left > 2_500_000) sleep((left - 2_000_000) / 1_000_000) else onSpinWait()
        }
    }

    private fun picture(): Picture? {
        val buffer = NativeCore.videoBuffer() ?: return null
        val width = NativeCore.frameWidth()
        val height = NativeCore.frameHeight()
        if (width <= 0 || height <= 0) return null
        val pixels = ByteArray(width * height * 4)
        buffer.duplicate().apply { position(0) }.get(pixels)
        return Picture(width, height, pixels)
    }

    private fun loadScript() {
        pack ?: return
        val packDir = File(AppFiles.packsDir, pack.id)
        val code = NativeCore.gameCode()
        val variant = if (pack.variants.isEmpty()) null
        else pack.variantFor(code, RomVersion.of(code, NativeCore::rawRead8), NativeCore.crc32())
        NativeCore.setGameVariant(variant?.id)
        NativeCore.setWriteRanges(
            pack.writeRanges.takeIf { it.isNotEmpty() }?.flatMap { listOf(it.first, it.last) }?.toLongArray())
        val source = pack.scriptFile?.let { File(packDir, it).readText() } ?: return
        scriptActive = LuaScript.load(source, packDir.absolutePath.replace('\\', '/'))
        if (!scriptActive) { System.err.println("${pack.id}: ${LuaScript.lastError()}"); return }
        unsupported = LuaScript.probe()
        if (unsupported != null) { scriptActive = false; LuaScript.unload(); return }
        LuaScript.setUi(ui)
        uiChanged = false
    }

    private fun companion() {
        pack ?: return
        val due = snapshotWanted
        if (due) {
            snapshotWanted = false
            if (uiChanged && scriptActive) { uiChanged = false; LuaScript.setUi(ui) }
            while (true) {
                val (name, args) = calls.poll() ?: break
                // Packs may read the game here but not change it yet: that needs the phone app's permission question.
                if (scriptActive) LuaScript.call(name, args, mayWrite = false)?.let(onActionResult)
            }
        }
        if (++framesSinceSnapshot < (60 / pack.tickHz).coerceAtLeast(1) && !due) return
        framesSinceSnapshot = 0
        val pending = CompanionSnapshot.gather(pack, NativeCoreMemoryReader, NativeCore.frameCounter(), scriptActive,
            unsupported = unsupported)
        onSnapshot(retained.accept(pending.finish()))
    }

    companion object {
        /** The fastest the phone app offers: a PC has the power to spare. */
        const val FAST_FORWARD = 10

        /** Which core the game needs; before anything touches [NativeCore]. */
        fun prepare(game: Game) { Console.current = game.platform.console }
    }
}

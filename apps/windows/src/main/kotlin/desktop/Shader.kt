package desktop

import android.content.Context
import com.khumam.gbaduo.companion.Fetch
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.ShaderChoice
import com.khumam.gbaduo.emu.ShaderLibrary
import com.khumam.gbaduo.emu.SlangChain
import com.khumam.gbaduo.emu.shaderlib.ShaderCatalogStore
import com.khumam.gbaduo.emu.shaderlib.ShaderDownloader
import com.khumam.gbaduo.emu.shaderlib.ShaderNode
import com.khumam.gbaduo.emu.shaderlib.ShaderTree
import com.khumam.gbaduo.library.artwork.UrlHttp
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** native/shade.cpp: the shader chain drawing off screen, from memory to memory. One thread only. */
private object Shade {
    init { System.loadLibrary("vdp_shade") }
    external fun open(): Long
    external fun draw(shade: Long, chain: Long, input: Long, width: Int, height: Int, output: Long, outWidth: Int, outHeight: Int, frame: Int): Boolean
    external fun close(shade: Long)
}

/** Draws the game's pictures through the chosen libretro shader, on a thread of its own so the game never waits for it. */
class Shader(private val present: (Frame) -> Unit, private val say: (String) -> Unit) {
    @Volatile private var wanted: ShaderChoice = ShaderChoice.OFF
    @Volatile private var ending = false
    @Volatile private var size = 0L
    private val next = AtomicReference<Frame?>()
    private var worker: Thread? = null

    fun setSize(width: Int, height: Int) { size = width.toLong() shl 32 or height.toLong() }

    fun choose(choice: ShaderChoice) {
        wanted = choice
        if (choice is ShaderChoice.Library && worker == null) worker = thread(isDaemon = true, name = "shader", block = ::run)
        LockSupport.unpark(worker)
    }

    /** True when the frame is the shader's now; it comes out of [present]. */
    fun takes(frame: Frame): Boolean {
        val thread = worker ?: return false
        if (wanted !is ShaderChoice.Library || ending) return false
        next.getAndSet(frame)?.close()
        LockSupport.unpark(thread)
        return true
    }

    fun end() { ending = true; LockSupport.unpark(worker); worker?.join(2_000) }

    private fun run() {
        val shade = runCatching { Shade.open() }.getOrDefault(0L)
        if (shade == 0L) { fail("This graphics card can't run shaders."); return }
        var path = ""
        // One for each of the DS's screens: many shaders remember the picture before.
        var chains = LongArray(0)
        var count = 0
        fun drop() { chains.forEach(SlangChain::destroy); chains = LongArray(0) }
        while (!ending) {
            val choice = wanted as? ShaderChoice.Library
            if (choice?.path.orEmpty() != path) { drop(); path = choice?.path.orEmpty() }
            val frame = next.getAndSet(null)
            if (frame == null) { LockSupport.park(this); continue }
            if (choice == null) { present(frame); continue }
            while (chains.size < if (frame.bottom == null) 1 else 2) {
                val root = ShaderLibrary.of(AppFiles.context).root
                val plan = SlangChain.prepare(root, path)
                val chain = if (plan == 0L) 0L else SlangChain.instantiate(plan)
                if (chain == 0L) break
                chains += chain
            }
            if (chains.isEmpty()) {
                fail("This shader didn't start: " + SlangChain.lastError().lineSequence().first().take(120))
                path = ""
                present(frame)
                continue
            }
            val room = size
            fun draw(picture: Picture, chain: Long): Picture? {
                val width = (room ushr 32).toInt().coerceAtLeast(picture.width.coerceAtMost(256))
                val height = room.toInt().coerceAtLeast(picture.height.coerceAtMost(192))
                return Picture.drawn(width, height) { Shade.draw(shade, chain, picture.address, picture.width, picture.height, it, width, height, count) }
            }
            val main = draw(frame.main, chains[0])
            val bottom = frame.bottom?.let { draw(it, chains.last()) }
            count++
            if (main == null) present(frame) else { present(Frame(main, bottom, frame.aspect, frame.keptWidth, frame.keptHeight, frame.widened, frame.wide).also { it.shownAt = frame.shownAt }); frame.close() }
        }
        next.getAndSet(null)?.close()
        drop()
        Shade.close(shade)
    }

    private fun fail(why: String) { wanted = ShaderChoice.OFF; say(why) }
}

/** The shader picked for each console, and the ones downloaded. */
object Shaders {
    private val prefs = AppFiles.context.getSharedPreferences("shaders", Context.MODE_PRIVATE)
    val library = ShaderLibrary.of(AppFiles.context)
    private val http = UrlHttp()
    val catalog = ShaderCatalogStore(http, File(AppFiles.home, "shaders/catalog.json"))
    val downloader = ShaderDownloader(http, library, AppFiles.downloads)

    fun of(console: Console): ShaderChoice =
        ShaderChoice.parse(prefs.getString(console.name, null)).takeIf { it is ShaderChoice.Library && library.isDownloaded(it.path) } ?: ShaderChoice.OFF

    fun set(console: Console, choice: ShaderChoice) = prefs.edit().putString(console.name, choice.id).apply()

    /** The presets the player picked and downloaded (not the ones that came along as part of another), by name. */
    var mine: List<String>
        get() = prefs.getString("mine", null).orEmpty().lines().filter { it.isNotBlank() && library.isDownloaded(it) }.sortedBy { it.lowercase() }
        set(value) = prefs.edit().putString("mine", value.distinct().joinToString("\n")).apply()
}

/** The menu's shader pages: the ones on this PC, and libretro's whole collection to download from. */
class ShaderMenu(
    private val console: Console,
    private val open: (MenuPage) -> Unit,
    private val back: () -> Unit,
    private val say: (String) -> Unit,
    private val chosen: (ShaderChoice) -> Unit,
) {
    fun show() {
        val now = Shaders.of(console)
        val choices = listOf(ShaderChoice.OFF) + Shaders.mine.map { ShaderChoice.Library(it) }
        open(MenuPage("Shader", choices.map { choice -> choice.displayName to { pick(choice) } } + ("Download more" to { browse() }),
            choices.indexOf(now), back, "Used for every ${console.label} game."))
    }

    private fun pick(choice: ShaderChoice) {
        Shaders.set(console, choice)
        chosen(choice)
        back()
    }

    private var cancelled = false

    private fun browse() {
        cancelled = false
        waiting("Getting the list of shaders…")
        thread(isDaemon = true) {
            val found = Shaders.catalog.load(refresh = false)
            SwingUtilities.invokeLater {
                if (!cancelled) when (found) {
                    is Fetch.Ok -> folder(ShaderTree(found.value.presets), found.value.sha, "")
                    is Fetch.Failed -> { say("Couldn't get the list. Check your connection."); show() }
                }
            }
        }
    }

    private fun waiting(text: String) = open(MenuPage("Shader", listOf("Cancel" to { cancelled = true; show() }), back = { cancelled = true; show() }, text = text))

    private fun folder(tree: ShaderTree, sha: String, path: String, focus: String? = null) {
        val nodes = tree.children(path)
        val start = if (path.isEmpty()) START.filter { p -> tree.children(p.substringBeforeLast('/')).any { it.path == p } } else emptyList()
        open(MenuPage(path.ifEmpty { "Download shaders" },
            start.map { "Good start: ${it.substringAfterLast('/').removeSuffix(".slangp")}" to { get(tree, sha, it) } } +
                nodes.map { node -> when (node) {
                    is ShaderNode.Folder -> "${node.name}/" to { folder(tree, sha, node.path) }
                    is ShaderNode.Preset -> node.name to { get(tree, sha, node.path) }
                } },
            start.size.takeIf { focus != null }?.plus(nodes.indexOfFirst { it.path == focus }) ?: 0,
            { if (path.isEmpty()) show() else folder(tree, sha, path.substringBeforeLast('/', ""), path) }))
    }

    private fun get(tree: ShaderTree, sha: String, path: String) {
        cancelled = false
        waiting("Downloading ${path.substringAfterLast('/')}…")
        thread(isDaemon = true) {
            val result = if (Shaders.library.isDownloaded(path)) Fetch.Ok(Unit) else Shaders.downloader.install(path, sha) { _, _ -> }
            SwingUtilities.invokeLater {
                if (result is Fetch.Ok) Shaders.mine += path
                if (!cancelled) {
                    if (result is Fetch.Ok) pick(ShaderChoice.Library(path))
                    else { say("Couldn't download it."); folder(tree, sha, path.substringBeforeLast('/', ""), path) }
                }
            }
        }
    }

    private companion object {
        val START = listOf("crt/crt-royale.slangp", "crt/crt-guest-advanced.slangp", "crt/crt-geom.slangp", "handheld/lcd-grid-v2.slangp", "edge-smoothing/xbrz/xbrz-freescale.slangp")
    }
}

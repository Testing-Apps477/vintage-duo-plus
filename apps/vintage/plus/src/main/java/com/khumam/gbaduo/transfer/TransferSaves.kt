package com.khumam.gbaduo.transfer

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * What a transfer calls a game's files, the same on every device: `save`, and `state/<emulator>/<slot>` with `.png` and
 * `.ra` beside it. The emulator is `main`, or on the PS1 `pcsx` or `swan`, which can't load each other's states.
 */
object TransferNames {
    const val SAVE = "save"
    const val MAIN = "main"
    const val PCSX = "pcsx"
    const val SWAN = "swan"
    const val AUTO = "auto"
    const val BEFORE_PACK = "before-pack"

    private val STATE = Regex("""state/(main|pcsx|swan)/(\d{1,3}|auto|before-pack)(\.png|\.ra)?""")

    data class State(val emulator: String, val slot: String, val ending: String)

    fun state(name: String): State? = STATE.matchEntire(name)?.destructured?.let { (emulator, slot, ending) -> State(emulator, slot, ending) }
    fun ofState(emulator: String, slot: String, ending: String): String? = "state/$emulator/$slot$ending".takeIf(STATE::matches)
}

/** Where a device keeps a game's files in the game's folder: a transfer's names to paths there and back. */
interface SaveLayout {
    /** Null for a file this device has no place for. */
    fun path(name: String): String?
    /** Null for a file that isn't a save or a save state, or only counts while the game runs (undo). */
    fun name(path: String): String?
    /** The folders to look in, "" for the game's own. */
    val folders: List<String>
}

/** The phone app's: `game.sav`, `states/slot3.ss`, and for a PS1 game on SwanStation `states-swanstation/slot3.ss`. */
class PhoneLayout(private val psx: Boolean) : SaveLayout {
    override val folders = listOf("", STATES, SWAN_STATES)

    override fun path(name: String): String? {
        if (name == TransferNames.SAVE) return SAVE
        val (emulator, slot, ending) = TransferNames.state(name) ?: return null
        val folder = when (emulator) {
            TransferNames.SWAN -> SWAN_STATES.takeIf { psx }
            TransferNames.PCSX -> STATES.takeIf { psx }
            else -> STATES.takeIf { !psx }
        } ?: return null
        val file = when (slot) {
            TransferNames.AUTO -> "auto"
            TransferNames.BEFORE_PACK -> "before-pack-write"
            else -> "slot${slot.toInt()}"
        }
        return "$folder/$file.ss$ending"
    }

    override fun name(path: String): String? {
        if (path == SAVE) return TransferNames.SAVE
        val (folder, file, ending) = STATE.matchEntire(path)?.destructured ?: return null
        val slot = when (file) {
            "auto" -> TransferNames.AUTO
            "before-pack-write" -> TransferNames.BEFORE_PACK
            else -> file.removePrefix("slot")
        }
        val emulator = if (!psx) TransferNames.MAIN else if (folder == SWAN_STATES) TransferNames.SWAN else TransferNames.PCSX
        return TransferNames.ofState(emulator, slot, ending)
    }

    private companion object {
        const val SAVE = "game.sav"
        const val STATES = "states"
        const val SWAN_STATES = "states-swanstation"
        val STATE = Regex("""(states|states-swanstation)/(slot\d+|auto|before-pack-write)\.ss(\.png|\.ra)?""")
    }
}

/** The Windows app's: `game.sav`, `state-3.state`, and for a PS1 game on PCSX ReARMed `state-3-pcsx.state`. */
class DesktopLayout(private val psx: Boolean) : SaveLayout {
    override val folders = listOf("")

    override fun path(name: String): String? {
        if (name == TransferNames.SAVE) return SAVE
        val (emulator, slot, ending) = TransferNames.state(name) ?: return null
        if (psx == (emulator == TransferNames.MAIN)) return null
        val file = slot.toIntOrNull()?.toString() ?: slot
        return "state-$file${if (emulator == TransferNames.PCSX) "-pcsx" else ""}.state$ending"
    }

    override fun name(path: String): String? {
        if (path == SAVE) return TransferNames.SAVE
        val (slot, pcsx, ending) = STATE.matchEntire(path)?.destructured ?: return null
        val emulator = if (!psx) TransferNames.MAIN else if (pcsx.isNotEmpty()) TransferNames.PCSX else TransferNames.SWAN
        return TransferNames.ofState(emulator, slot, ending)
    }

    private companion object {
        const val SAVE = "game.sav"
        val STATE = Regex("""state-(\d+|auto|before-pack)(-pcsx)?\.state(\.png|\.ra)?""")
    }
}

/** What a device has of one game. Times are its own clock's, in milliseconds; 0 for none. */
data class SaveSummary(val states: Int, val newestState: Long, val save: Long, val bytes: Long) {
    val isEmpty get() = states == 0 && save == 0L

    /** The same moments by a clock that is [by] ahead of this one. */
    fun shifted(by: Long) = copy(newestState = if (newestState == 0L) 0 else newestState + by, save = if (save == 0L) 0 else save + by)

    /**
     * Whether putting this in the place of [other] goes back in time: by the newest save state, or by the game's own
     * save when one of the two has no states.
     */
    fun isOlderThan(other: SaveSummary): Boolean {
        val byStates = newestState > 0 && other.newestState > 0
        val mine = if (byStates) newestState else maxOf(newestState, save)
        val theirs = if (byStates) other.newestState else maxOf(other.newestState, other.save)
        return theirs > 0 && mine < theirs - SAME_MS
    }

    fun toJson(): JSONObject = JSONObject().put("states", states).put("newestState", newestState).put("save", save).put("bytes", bytes)

    companion object {
        /** Some disks keep times to two seconds. */
        private const val SAME_MS = 3_000L

        fun of(json: JSONObject) = SaveSummary(json.getInt("states"), json.getLong("newestState"), json.getLong("save"), json.getLong("bytes"))
    }
}

/** One game's save and save states in its [folder], to send, or to replace with another device's. Not while the game writes to them. */
class SaveFiles(val folder: File, private val layout: SaveLayout) {

    fun files(): Map<String, File> = layout.folders.flatMap { sub ->
        File(folder, sub).listFiles().orEmpty().filter { it.isFile }.mapNotNull { file ->
            layout.name(if (sub.isEmpty()) file.name else "$sub/${file.name}")?.let { it to file }
        }
    }.toMap()

    fun summary(): SaveSummary {
        val files = files()
        val states = files.filterKeys { TransferNames.state(it)?.ending == "" }
        return SaveSummary(states.size,
            // The one from before a pack's changes is a way back, not where the player is.
            states.filterKeys { TransferNames.state(it)?.slot != TransferNames.BEFORE_PACK }.values.maxOfOrNull { it.lastModified() } ?: 0,
            files[TransferNames.SAVE]?.takeIf { it.length() > 0 }?.lastModified() ?: 0, files.values.sumOf { it.length() })
    }

    /** Sends everything. [progress]: the bytes so far. */
    fun write(to: OutputStream, progress: (Long) -> Unit = {}) {
        val digest = MessageDigest.getInstance("SHA-256")
        val deflater = Deflater(Deflater.BEST_SPEED)
        try {
            val zip = DeflaterOutputStream(to, deflater, BUFFER)
            val out = DataOutputStream(DigestOutputStream(zip, digest))
            var sent = 0L
            for ((name, file) in files()) {
                // Its length first: a file that changes while it is sent makes the transfer fail instead of arriving mixed up.
                val length = file.length()
                out.writeUTF(name)
                out.writeLong(file.lastModified())
                out.writeLong(length)
                file.inputStream().use { from -> copy(from, out, length) { sent += it; progress(sent) } }
            }
            out.writeUTF("")
            out.flush()
            zip.write(digest.digest())
            zip.finish()
            to.flush()
        } finally { deflater.end() }
    }

    /** Receives what [write] sent, beside the game's own files, which stay as they are until [replace]. */
    fun receive(from: InputStream, clockAhead: Long = 0, progress: (Long) -> Unit = {}): Incoming {
        incoming.deleteRecursively()
        if (!incoming.mkdirs()) throw IOException("can't write to ${folder.path}")
        val inflater = Inflater()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            // Not gzip: its reader looks for another part after the end, and waits for it on a connection that stays open.
            val zip = InflaterInputStream(from, inflater, BUFFER)
            val input = DataInputStream(DigestInputStream(zip, digest))
            val names = LinkedHashSet<String>()
            var got = 0L
            while (true) {
                val name = input.readUTF()
                if (name.isEmpty()) break
                val modified = input.readLong()
                val length = input.readLong()
                val path = layout.path(name)
                if (length !in 0..MOST_BYTES || name != TransferNames.SAVE && TransferNames.state(name) == null || !names.add(name)) throw IOException("not a save: $name")
                val file = path?.let { File(incoming, it) }
                file?.parentFile?.mkdirs()
                val out = file?.outputStream() ?: Nowhere
                out.use { copy(input, it, length) { n -> got += n; progress(got) } }
                file?.setLastModified(modified + clockAhead)
            }
            val sum = digest.digest()
            val told = ByteArray(sum.size)
            DataInputStream(zip).readFully(told)
            // To the very end, so the connection has nothing unread when it is closed.
            while (zip.read() >= 0) Unit
            if (!sum.contentEquals(told)) throw IOException("the saves arrived damaged")
            // Nothing in it would only delete.
            if (names.isEmpty()) throw IOException("there are no saves in it")
            return Incoming(names)
        } catch (e: Exception) {
            incoming.deleteRecursively()
            throw e as? IOException ?: IOException(e)
        } finally { inflater.end() }
    }

    class Incoming internal constructor(val names: Set<String>)

    fun discard() { incoming.deleteRecursively() }

    /**
     * Puts what was received in the place of all of the game's saves and save states, for good. All or nothing: when a
     * file can't be moved, or the device goes off half-way (see [recover]), the old ones are back.
     */
    fun replace(received: Incoming) {
        old.deleteRecursively()
        if (!old.mkdirs()) throw IOException("can't write to ${folder.path}")
        try {
            for (file in files().values) move(file, File(old, file.relativeTo(folder).path))
            allMoved.createNewFile()
            incoming.walkTopDown().filter { it.isFile }.toList().forEach { move(it, File(folder, it.relativeTo(incoming).path)) }
        } catch (e: Exception) {
            restore()
            throw e as? IOException ?: IOException(e)
        }
        // From here the new ones hold, whatever happens to the old.
        move(old, done.also { it.deleteRecursively() })
        // A PSP game's memory stick is laid out from its save (PspSaves): without one there is nothing to lay out.
        if (TransferNames.SAVE !in received.names) {
            File(folder, "memstick/PSP/SAVEDATA").deleteRecursively()
            File(folder, "memstick-saved.txt").delete()
        }
        done.deleteRecursively()
        incoming.deleteRecursively()
    }

    /** Before the game starts: puts back what a transfer that was cut off had moved away, and clears up after one that was done. */
    fun recover() {
        if (old.isDirectory) restore()
        done.deleteRecursively()
        incoming.deleteRecursively()
    }

    private fun restore() {
        // With all of the old ones moved away, what is in their place are new ones. Before that, it's old ones still to be moved.
        if (allMoved.exists()) { files().values.forEach { it.delete() }; allMoved.delete() }
        val moved = old.walkTopDown().filter { it.isFile }.toList()
        for (file in moved) runCatching { move(file, File(folder, file.relativeTo(old).path)) }
        if (old.walkTopDown().none { it.isFile }) old.deleteRecursively()
        incoming.deleteRecursively()
    }

    private val incoming = File(folder, "transfer-new")
    private val old = File(folder, "transfer-old")
    private val allMoved = File(old, "all")
    private val done = File(folder, "transfer-done")

    private companion object {
        const val BUFFER = 64 * 1024
        const val MOST_BYTES = 1L shl 30

        /** For a file this device has no place for. */
        val Nowhere = object : OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }

        fun move(from: File, to: File) {
            to.parentFile?.mkdirs()
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }

        fun copy(from: InputStream, to: OutputStream, length: Long, moved: (Int) -> Unit) {
            val buffer = ByteArray(BUFFER)
            var left = length
            while (left > 0) {
                val n = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (n < 0) throw IOException("the transfer was cut off")
                to.write(buffer, 0, n)
                left -= n
                moved(n)
            }
        }
    }
}

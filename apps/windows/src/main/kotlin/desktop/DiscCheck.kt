package desktop

import android.content.Context
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.emu.NativeDisc
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater
import org.json.JSONObject

/**
 * Whether a disc image is a PS1's, or for a .cso a PSP's. A PS2, GameCube, Wii, Saturn or Dreamcast game comes in the
 * same kinds of files, so what is on the disc decides. Each answer is kept until the file changes.
 */
object DiscCheck {
    private const val SECTOR = 2048
    private val prefs = AppFiles.context.getSharedPreferences("disc_checks", Context.MODE_PRIVATE)
    private val answers = ConcurrentHashMap<String, String>()
    @Volatile private var changed = false

    init {
        prefs.getString("answers", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let { kept -> kept.keys().forEach { answers[it] = kept.getString(it) } }
    }

    /** Blocking. */
    fun plays(file: File): Boolean {
        val stamp = "${file.length()}:${file.lastModified()}:"
        answers[file.path]?.takeIf { it.startsWith(stamp) }?.let { return it.endsWith("yes") }
        // One that can't be read now may be on a drive that is away: it stays listed, and is looked at again next time.
        val answer = runCatching { look(file) }.getOrNull() ?: return true
        answers[file.path] = stamp + if (answer) "yes" else "no"
        changed = true
        return answer
    }

    fun save() {
        if (!changed) return
        changed = false
        prefs.edit().putString("answers", JSONObject(answers.toMap()).toString()).apply()
    }

    /** Null when it can't tell. */
    private fun look(file: File): Boolean? = when (DiscFiles.extension(file.name)) {
        "m3u" -> beside(file, DiscFiles.playlistEntries(file.readText()))?.let(::look)
        "cue", "toc" -> beside(file, DiscFiles.sheetFiles(file.readText()))?.let(::image)
        "cso" -> packed(file)
        "chd" -> {
            val handle = NativeDisc.chdOpen(file.absolutePath.replace('\\', '/'))
            if (handle == 0L) false.takeIf { dvd(file) }
            else try { contents { position, out -> NativeDisc.chdRead(handle, position, out, 0, out.size) == out.size }?.ps1 ?: false } finally { NativeDisc.chdClose(handle) }
        }
        "pbp", "cbn" -> true // a PSP's .pbp was told apart before, and no other console has these
        else -> image(file)
    }

    /** A .chd made from a DVD, which the PS1 never had: its header says the size of a sector. */
    private fun dvd(file: File) = RandomAccessFile(file, "r").use { open ->
        val head = ByteArray(64).also(open::readFully)
        String(head, 0, 8, Charsets.ISO_8859_1) == "MComprHD" && head[62].toInt() == SECTOR shr 8 && head[63].toInt() == 0 && head[61].toInt() == 0
    }

    /** The disc inside a .cso, whose sectors are packed one by one; the start of the file says where each is. */
    private fun packed(file: File): Boolean? = RandomAccessFile(file, "r").use { open ->
        val head = ByteArray(24).also(open::readFully)
        val block = head.number(16)
        if (block !in 512L..(1L shl 20)) return null
        val out = ByteArray(block.toInt())
        contents { position, sector ->
            var done = 0
            while (done < sector.size) {
                val index = (position + done) / block
                val ends = ByteArray(8)
                open.seek(24 + index * 4)
                open.readFully(ends)
                val (from, to) = listOf(0, 4).map { (ends.number(it) and 0x7FFFFFFF) shl head[21].toInt() }
                open.seek(from)
                if (ends[3] < 0) open.readFully(out) // stored as it is
                else Inflater(true).run { try { setInput(ByteArray((to - from).coerceIn(0, 2 * block).toInt()).also(open::readFully)); inflate(out) } finally { end() } }
                val start = ((position + done) % block).toInt()
                val count = minOf(sector.size - done, out.size - start)
                out.copyInto(sector, done, start, start + count)
                done += count
            }
            true
        }?.let { "PSP_GAME" in it.names }
    }

    private fun beside(file: File, names: List<String>): File? = names.firstOrNull()?.let { name ->
        listOf(File(name), File(file.absoluteFile.parentFile, name), File(file.absoluteFile.parentFile, name.substringAfterLast('/').substringAfterLast('\\')))
            .firstOrNull { it.isAbsolute && it.isFile && it.absoluteFile != file.absoluteFile }
    }

    /** How a raw image stores its sectors: their size, and where the data starts in one. */
    private val LAYOUTS = listOf(2048 to 0, 2352 to 24, 2352 to 16, 2336 to 8, 2448 to 24, 2448 to 16)

    private fun image(file: File): Boolean = RandomAccessFile(file, "r").use { open ->
        fun read(position: Long, out: ByteArray): Boolean {
            if (position < 0 || position + out.size > open.length()) return false
            open.seek(position)
            open.readFully(out)
            return true
        }
        for ((size, start) in LAYOUTS) {
            val found = contents { position, out -> read(position / SECTOR * size + start + position % SECTOR, out) }
            if (found != null) return found.ps1
        }
        // A disc without files can still carry the PS1's licence.
        val head = ByteArray(minOf(open.length(), 16L * 2448).toInt())
        read(0, head) && "Sony Computer Entertainment" in String(head, Charsets.ISO_8859_1)
    }

    private class Contents(val names: Set<String>, val ps1: Boolean)

    /** What the disc's files say, or null when it isn't a disc with files. [read] fills an array from a place in the disc's data, one sector at most. */
    private fun contents(read: (Long, ByteArray) -> Boolean): Contents? {
        val volume = ByteArray(SECTOR)
        if (!read(16L * SECTOR, volume) || String(volume, 1, 5, Charsets.ISO_8859_1) != "CD001") return null
        val names = HashMap<String, Long>()
        val folder = volume.number(156 + 2)
        val sector = ByteArray(SECTOR)
        for (n in 0 until (volume.number(156 + 10) / SECTOR).coerceAtMost(16)) {
            if (!read((folder + n) * SECTOR, sector)) break
            var at = 0
            while (at + 33 < SECTOR) {
                val length = sector[at].toInt() and 0xFF
                val name = sector[at + 32].toInt() and 0xFF
                if (length == 0 || at + 33 + name > SECTOR) break
                names[String(sector, at + 33, name, Charsets.ISO_8859_1).substringBefore(';').uppercase()] = sector.number(at + 2)
                at += length
            }
        }
        // The PS2 starts its games from a BOOT2 line, the PS1 from a BOOT line or from PSX.EXE.
        val lines = names["SYSTEM.CNF"]?.let { at -> sector.takeIf { read(at * SECTOR, it) } }
            ?.let { String(it, Charsets.ISO_8859_1).substringBefore('\u0000').lines() }.orEmpty().map { it.substringBefore('=').trim().uppercase() }
        return Contents(names.keys, "BOOT2" !in lines && ("BOOT" in lines || "PSX.EXE" in names))
    }

    private fun ByteArray.number(at: Int): Long = (0..3).sumOf { (this[at + it].toLong() and 0xFF) shl (8 * it) }
}

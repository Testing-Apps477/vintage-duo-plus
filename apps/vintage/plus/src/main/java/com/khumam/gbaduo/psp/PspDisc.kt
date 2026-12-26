package com.khumam.gbaduo.psp

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.emu.NativeDisc
import java.util.zip.Inflater

/**
 * What a PSP game file says about itself. A PSP game shares its file types with the PS1 (.iso, .chd, .pbp), so its
 * contents decide which of the two it is, and its PARAM.SFO gives its id ("ULUS10041"). The reading is pure (see
 * [Source]) and unit tested; [open] is the only part that needs Android.
 */
object PspDisc {

    /** [serial]: the game's id as "ULUS-10041", or "" for homebrew, whose id is often a made-up one. [title]: its own name, maybe "". */
    data class Info(val serial: String, val title: String)

    /** Bytes at any position: a file, or the disc inside a compressed one. */
    interface Source {
        /** Reads up to [length] bytes at [position] into [out]; how many came, 0 or less at the end. */
        fun read(position: Long, out: ByteArray, offset: Int, length: Int): Int
    }

    /** The files whose contents have to be looked at to tell a PSP game from a PS1 one. */
    private val SHARED_EXTENSIONS = setOf("iso", "chd", "pbp")

    fun maybePsp(fileName: String): Boolean = DiscFiles.extension(fileName).let { it in SHARED_EXTENSIONS || it == "cso" }

    /** The game's identity, which keeps its saves, states, pack and cheats together: its serial, else its file's name. */
    fun identityCrc32(serial: String, fileName: String): Long = DiscFiles.identityCrc32(serial, DiscFiles.stem(fileName))

    /** The PSP game in the file at [uri], or null when it is a PS1 game (or can't be read). Blocking: a few small reads. */
    fun open(context: Context, uri: Uri, fileName: String): Info? {
        if (!maybePsp(fileName)) return null
        // Only the PSP has .cso files, so one that can't be read is still a PSP game.
        val fallback = if (DiscFiles.extension(fileName) == "cso") Info("", "") else null
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { file -> read(file, fileName) }
        }.getOrNull() ?: fallback
    }

    private fun read(file: ParcelFileDescriptor, fileName: String): Info? {
        if (DiscFiles.extension(fileName) == "chd") {
            val handle = NativeDisc.chdOpen("/proc/self/fd/${file.fd}")
            if (handle == 0L) return null
            try {
                return iso(object : Source {
                    override fun read(position: Long, out: ByteArray, offset: Int, length: Int) =
                        NativeDisc.chdRead(handle, position, out, offset, length)
                })
            } finally {
                NativeDisc.chdClose(handle)
            }
        }
        return identify(object : Source {
            override fun read(position: Long, out: ByteArray, offset: Int, length: Int) =
                Os.pread(file.fileDescriptor, out, offset, length, position)
        })
    }

    /** The PSP game in [file] (.iso, .cso or .pbp, told apart by their first bytes), or null when it isn't one. */
    fun identify(file: Source): Info? {
        val head = file.bytes(0, 4) ?: return null
        return when (String(head, Charsets.ISO_8859_1)) {
            "\u0000PBP" -> pbp(file)
            "CISO" -> CsoSource.open(file)?.let(::iso) ?: Info("", "")
            else -> iso(file)
        }
    }

    /** A disc image: a PSP one says so in its volume descriptor and has PSP_GAME/PARAM.SFO. */
    private fun iso(disc: Source): Info? {
        val volume = disc.bytes(16L * SECTOR, SECTOR) ?: return null
        if (String(volume, 1, 5, Charsets.ISO_8859_1) != "CD001") return null
        val system = String(volume, 8, 32, Charsets.ISO_8859_1).trim()
        val game = find(disc, volume.le32(156 + 2), volume.le32(156 + 10), "PSP_GAME")
        if (system != "PSP GAME" && game == null) return null
        val sfo = game?.let { find(disc, it.first, it.second, "PARAM.SFO") }
            ?.let { (sector, size) -> disc.bytes(sector * SECTOR, size.toInt().coerceIn(0, MAX_SFO)) }
        return info(sfo?.let(::sfo).orEmpty())
    }

    /** Where [name] is in the directory at [sector]: its first sector and its size in bytes. */
    private fun find(disc: Source, sector: Long, size: Long, name: String): Pair<Long, Long>? {
        val directory = disc.bytes(sector * SECTOR, size.coerceIn(0, MAX_DIRECTORY).toInt()) ?: return null
        var at = 0
        while (at + 33 < directory.size) {
            val length = directory[at].toInt() and 0xFF
            if (length == 0) {
                at = (at / SECTOR + 1) * SECTOR // entries don't cross sectors: the rest of this one is empty
                continue
            }
            val nameLength = directory[at + 32].toInt() and 0xFF
            if (at + 33 + nameLength <= directory.size) {
                val found = String(directory, at + 33, nameLength, Charsets.ISO_8859_1).substringBefore(';')
                if (found.equals(name, true)) return directory.le32(at + 2) to directory.le32(at + 10)
            }
            at += length
        }
        return null
    }

    /** An EBOOT.PBP: a PSP game or homebrew, or a PS1 game sold for the PSP (which PCSX ReARMed plays). */
    private fun pbp(file: Source): Info? {
        val header = file.bytes(0, 0x28) ?: return null
        val sfoAt = header.le32(8)
        val sfoSize = (header.le32(12) - sfoAt).coerceIn(0, MAX_SFO.toLong()).toInt()
        val values = file.bytes(sfoAt, sfoSize)?.let(::sfo).orEmpty()
        val data = file.bytes(header.le32(0x24), 10)?.let { String(it, Charsets.ISO_8859_1) }.orEmpty()
        if (values["CATEGORY"] == "ME" || data.startsWith("PSISOIMG") || data.startsWith("PSTITLEIMG")) return null
        return info(values)
    }

    private fun info(sfo: Map<String, String>): Info {
        // "MG" is a program on the memory stick, not a game sold for the PSP: its id is whatever its maker left in.
        val id = if (sfo["CATEGORY"] == "MG") "" else sfo["DISC_ID"].orEmpty().trim().uppercase()
        val serial = if (ID.matches(id)) id.substring(0, 4) + "-" + id.substring(4) else ""
        return Info(serial, sfo["TITLE"].orEmpty().replace(Regex("\\s+"), " ").trim())
    }

    private val ID = Regex("[A-Z]{4}[0-9]{5}")

    /** PARAM.SFO's text values by name. */
    fun sfo(data: ByteArray): Map<String, String> {
        if (data.size < 20 || String(data, 0, 4, Charsets.ISO_8859_1) != "\u0000PSF") return emptyMap()
        val keys = data.le32(8).toInt()
        val values = data.le32(12).toInt()
        val out = HashMap<String, String>()
        for (i in 0 until data.le32(16).coerceIn(0, 256).toInt()) {
            val entry = 20 + i * 16
            if (entry + 16 > data.size) break
            val format = data.le16(entry + 2)
            if (format != 0x0204 && format != 0x0004) continue
            val key = data.text(keys + data.le16(entry), 64) ?: continue
            out[key] = data.text(values + data.le32(entry + 12).toInt(), data.le32(entry + 4).coerceIn(0, 4096).toInt()) ?: continue
        }
        return out
    }

    private const val SECTOR = 2048
    private const val MAX_SFO = 64 * 1024
    private const val MAX_DIRECTORY = 256L * 1024

    /** Exactly [length] bytes at [position], or null when they aren't all there. */
    internal fun Source.bytes(position: Long, length: Int): ByteArray? {
        if (position < 0 || length < 0) return null
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val n = read(position + done, out, done, length - done)
            if (n <= 0) return null
            done += n
        }
        return out
    }

    internal fun ByteArray.le16(at: Int): Int = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)

    internal fun ByteArray.le32(at: Int): Long = le16(at).toLong() or (le16(at + 2).toLong() shl 16)

    /** UTF-8 text at [at], up to its NUL and [limit] bytes at most. */
    private fun ByteArray.text(at: Int, limit: Int): String? {
        if (at < 0 || at >= size) return null
        var end = at
        while (end < size && end - at < limit && this[end] != 0.toByte()) end++
        return String(this, at, end - at, Charsets.UTF_8)
    }
}

/** The disc inside a .cso: blocks deflated one by one, found through an index at the start of the file. */
private class CsoSource(private val file: PspDisc.Source, private val size: Long, private val block: Int, private val align: Int) : PspDisc.Source {
    private var cached = -1L
    private var data = ByteArray(0)

    override fun read(position: Long, out: ByteArray, offset: Int, length: Int): Int {
        if (position >= size) return 0
        val index = position / block
        if (index != cached) {
            data = load(index) ?: return -1
            cached = index
        }
        val from = (position % block).toInt()
        val count = minOf(length, data.size - from)
        if (count > 0) data.copyInto(out, offset, from, from + count)
        return count
    }

    private fun load(index: Long): ByteArray? = with(PspDisc) {
        val entries = file.bytes(HEADER + index * 4, 8) ?: return null
        val start = (entries.le32(0) and OFFSET) shl align
        val end = (entries.le32(4) and OFFSET) shl align
        if (entries.le32(0) and OFFSET.inv() != 0L) return file.bytes(start, block) // stored as it is
        val packed = file.bytes(start, (end - start).coerceIn(0, block * 2L).toInt()) ?: return null
        val out = ByteArray(block)
        val inflater = Inflater(true)
        try {
            inflater.setInput(packed)
            var done = 0
            while (done < block) {
                val n = inflater.inflate(out, done, block - done)
                if (n <= 0) break
                done += n
            }
            if (done == block) out else null
        } catch (e: java.util.zip.DataFormatException) {
            null
        } finally {
            inflater.end()
        }
    }

    companion object {
        private const val HEADER = 24L
        private const val OFFSET = 0x7FFFFFFFL

        fun open(file: PspDisc.Source): CsoSource? = with(PspDisc) {
            val header = file.bytes(0, HEADER.toInt()) ?: return null
            val block = header.le32(16)
            if (block !in 512L..(1L shl 20)) return null
            CsoSource(file, header.le32(8) or (header.le32(12) shl 32), block.toInt(), header[21].toInt() and 0x1F)
        }
    }
}

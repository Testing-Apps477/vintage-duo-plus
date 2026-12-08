package com.khumam.gbaduo.ds

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import com.khumam.gbaduo.library.RomArchive
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * A DS ROM where the core can open it by path.
 *
 * The library's folders are Storage Access Framework documents, which have no paths. A bare .nds is opened
 * once and handed to the core as its descriptor's name, `/proc/self/fd/N`: no copy, no storage permission.
 * That name must never be opened again (Android's storage refuses a second open of a document the app has no
 * permission for), so the core and [head] / [crc32] read the open descriptor itself, by position. A ROM in a
 * zip or 7z is unpacked into the session's folder in the app's cache instead. The folder also holds the
 * session's system folder (see DsBios.linkInto). Close the mount once the core has let go of the game.
 */
class RomMount private constructor(
    /** This session's folder. */
    val dir: File,
    /** The ROM file to give the core. */
    val path: String,
    /** The ROM's own file name (the entry's, for an archive). */
    val romName: String,
    private val descriptor: ParcelFileDescriptor?,
) : Closeable {

    @Volatile private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        runCatching { descriptor?.close() }
        dir.deleteRecursively()
    }

    /** Reads up to [length] bytes at [offset] into [buffer]; how many, 0 at the end. Never moves the descriptor. */
    private fun readAt(offset: Long, buffer: ByteArray, length: Int, file: java.io.RandomAccessFile?): Int {
        val fd = descriptor?.fileDescriptor
        if (fd != null) return Os.pread(fd, buffer, 0, length, offset)
        file!!.seek(offset)
        return file.read(buffer, 0, length).coerceAtLeast(0)
    }

    private fun <T> reading(block: (java.io.RandomAccessFile?) -> T): T =
        if (descriptor != null) block(null) else java.io.RandomAccessFile(path, "r").use(block)

    /** The first [length] bytes of the ROM (fewer if it is shorter). */
    fun head(length: Int): ByteArray = reading { file ->
        val buffer = ByteArray(length)
        var read = 0
        while (read < length) {
            val chunk = ByteArray(length - read)
            val n = readAt(read.toLong(), chunk, chunk.size, file)
            if (n <= 0) break
            System.arraycopy(chunk, 0, buffer, read, n)
            read += n
        }
        buffer.copyOf(read)
    }

    /** CRC32 of the whole ROM. Blocking. */
    fun crc32(): Long = reading { file ->
        val crc = java.util.zip.CRC32()
        val buffer = ByteArray(256 * 1024)
        var offset = 0L
        while (true) {
            val n = readAt(offset, buffer, buffer.size, file)
            if (n <= 0) break
            crc.update(buffer, 0, n)
            offset += n
        }
        crc.value
    }

    companion object {
        /** A session folder this old is left over: no session lasts two days. */
        private const val STALE_MS = 48L * 60 * 60 * 1000

        /** Lays out the ROM at [uri] (named [fileName]). Blocking: call off the main thread. Throws IOException. */
        fun open(context: Context, uri: Uri, fileName: String): RomMount {
            val root = File(context.cacheDir, "roms").apply { mkdirs() }
            // Sessions that ended without closing (the app was killed) leave their folders behind.
            val stale = System.currentTimeMillis() - STALE_MS
            root.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.deleteRecursively() }
            val dir = File(root, UUID.randomUUID().toString())
            if (!dir.mkdirs()) throw IOException("Could not make ${dir.path}")
            val safe: (String) -> String = { it.substringAfterLast('/').replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "game.nds" } }
            try {
                if (RomArchive.isArchiveName(fileName)) {
                    val rom = context.contentResolver.openInputStream(uri)?.use { RomArchive.readRom(fileName, it.buffered(256 * 1024)) }
                        ?: throw IOException("No DS ROM in $fileName")
                    val target = File(dir, safe(rom.fileName))
                    target.writeBytes(rom.bytes)
                    return RomMount(dir, target.path, rom.fileName, null)
                }
                val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Could not open $fileName")
                return RomMount(dir, "/proc/self/fd/${descriptor.fd}", fileName, descriptor)
            } catch (e: Exception) {
                dir.deleteRecursively()
                throw if (e is IOException) e else IOException(e)
            }
        }
    }
}

package com.khumam.gbaduo.ds

import android.content.Context
import android.net.Uri
import android.system.Os
import java.io.File
import java.io.IOException

/**
 * The DS BIOS and firmware files the player gave the app (Settings > DS BIOS and firmware), kept in the
 * app's own storage. None is bundled or downloaded: without them melonDS runs its own free replacement
 * BIOS and a generated firmware and starts games directly, which plays nearly everything. With all three,
 * games start through the DS's own boot (health-and-safety screen and all) when "Boot through the DS menu"
 * would; the core picks them up by name.
 */
object DsBios {
    /** One of the three files: its name in the core's system folder, and its sizes. */
    enum class Part(val fileName: String, val label: String, val sizes: Set<Int>) {
        ARM9("bios9.bin", "ARM9 BIOS (bios9.bin)", setOf(4 * 1024)),
        ARM7("bios7.bin", "ARM7 BIOS (bios7.bin)", setOf(16 * 1024)),
        FIRMWARE("firmware.bin", "Firmware (firmware.bin)", setOf(128 * 1024, 256 * 1024, 512 * 1024)),
    }

    fun dir(context: Context): File = File(context.filesDir, "ds_bios").apply { mkdirs() }

    fun file(context: Context, part: Part): File? = File(dir(context), part.fileName).takeIf { it.isFile && it.length().toInt() in part.sizes }

    /** What a file of this size is, or null when no part is that size. */
    fun partForSize(size: Int): Part? = Part.entries.firstOrNull { size in it.sizes }

    /**
     * Copies the file at [uri] in as the part its size says it is. Throws IOException (with a reason the player
     * can read) when it is none of them.
     */
    fun import(context: Context, uri: Uri): Part {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(512 * 1024 + 1)
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
            buffer.copyOf(read)
        } ?: throw IOException("That file couldn't be read.")
        val part = partForSize(bytes.size)
            ?: throw IOException("That's not a DS BIOS or firmware: bios9.bin is 4 KB, bios7.bin 16 KB, firmware.bin 256 KB.")
        val target = File(dir(context), part.fileName)
        val partial = File(dir(context), part.fileName + ".part")
        partial.writeBytes(bytes)
        if (!partial.renameTo(target)) {
            partial.delete()
            throw IOException("Couldn't save the file.")
        }
        return part
    }

    fun remove(context: Context, part: Part) {
        File(dir(context), part.fileName).delete()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("ds_bios", Context.MODE_PRIVATE)

    /** Ignore the player's files and run the free BIOS anyway (a game that dislikes a real one). */
    fun useFree(context: Context): Boolean = prefs(context).getBoolean("free", false)
    fun setUseFree(context: Context, on: Boolean) = prefs(context).edit().putBoolean("free", on).apply()

    /**
     * A folder for this session's core with links to the player's files, inside [parent]; empty when the
     * player chose the free BIOS. The BIOS goes in only as a pair: one alone can't boot.
     */
    fun linkInto(context: Context, parent: File): File {
        val system = File(parent, "system").apply { mkdirs() }
        if (useFree(context)) return system
        val arm9 = file(context, Part.ARM9)
        val arm7 = file(context, Part.ARM7)
        val links = ArrayList<File>()
        if (arm9 != null && arm7 != null) { links += arm9; links += arm7 }
        file(context, Part.FIRMWARE)?.let { links += it }
        for (file in links) runCatching { Os.symlink(file.absolutePath, File(system, file.name).path) }
        return system
    }
}

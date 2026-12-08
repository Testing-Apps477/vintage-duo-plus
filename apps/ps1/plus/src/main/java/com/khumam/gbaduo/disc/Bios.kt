package com.khumam.gbaduo.disc

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import java.io.File
import java.io.IOException

/**
 * The PlayStation BIOS files the player gave the app (Settings > PS1 BIOS), kept in the app's own
 * storage. None is bundled or downloaded: without one, PCSX ReARMed runs its built-in HLE BIOS,
 * which plays most games but not all (and shows no boot logo). With several, the core picks the one
 * matching each game's region.
 */
object Bios {
    /** Every PlayStation BIOS is 512 KB. */
    const val SIZE = 512 * 1024

    fun dir(context: Context): File = File(context.filesDir, "bios").apply { mkdirs() }

    fun list(context: Context): List<File> = dir(context).listFiles()?.filter { it.isFile && it.length() == SIZE.toLong() }
        ?.sortedBy { it.name.lowercase() }.orEmpty()

    /** "US", "Europe" or "Japan", from the region letter the BIOS carries (where PCSX ReARMed reads it too). */
    fun region(file: File): String = runCatching {
        file.inputStream().use { input ->
            input.skip(0x7ff51L)
            val bytes = ByteArray(2)
            if (input.read(bytes) != 2) return@use "?"
            when (bytes[1].toInt().toChar()) {
                'E' -> "Europe"
                'J' -> "Japan"
                else -> "US"
            }
        }
    }.getOrDefault("?")

    /**
     * Copies the file at [uri] in, under its own name. Throws IOException (with a reason the player can read)
     * when it isn't a PlayStation BIOS: the wrong size, or without Sony's copyright string.
     */
    fun import(context: Context, uri: Uri): File {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "bios.bin"
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(SIZE + 1)
            var read = 0
            while (read < buffer.size) {
                val n = input.read(buffer, read, buffer.size - read)
                if (n < 0) break
                read += n
            }
            buffer.copyOf(read)
        } ?: throw IOException("That file couldn't be read.")
        if (bytes.size != SIZE) throw IOException("A PlayStation BIOS is 512 KB; that file is ${bytes.size / 1024} KB.")
        if (!String(bytes, 0, 0x1000, Charsets.ISO_8859_1).contains("Sony Computer Entertainment")) {
            throw IOException("That file isn't a PlayStation BIOS.")
        }
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").let { if (it.contains('.')) it else "$it.bin" }
        val target = File(dir(context), safe)
        val partial = File(dir(context), "$safe.part")
        partial.writeBytes(bytes)
        if (!partial.renameTo(target)) {
            partial.delete()
            throw IOException("Couldn't save the BIOS.")
        }
        return target
    }

    fun remove(file: File) {
        file.delete()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("psx_bios", Context.MODE_PRIVATE)

    /** Run the built-in HLE BIOS even when a BIOS file is there. */
    fun useHle(context: Context): Boolean = prefs(context).getBoolean("hle", false)
    fun setUseHle(context: Context, on: Boolean) = prefs(context).edit().putBoolean("hle", on).apply()

    /** Show the PlayStation boot logo when a game starts (a BIOS file only). */
    fun showBootLogo(context: Context): Boolean = prefs(context).getBoolean("boot_logo", false)
    fun setShowBootLogo(context: Context, on: Boolean) = prefs(context).edit().putBoolean("boot_logo", on).apply()

    /**
     * A folder for this session's core to look for BIOS files in, inside [parent], linking to the player's.
     * A new folder each game, so the core (which scans a folder once) sees one just added.
     */
    fun linkInto(context: Context, parent: File): File {
        val system = File(parent, "system").apply { mkdirs() }
        for (file in list(context)) runCatching { Os.symlink(file.absolutePath, File(system, file.name).path) }
        return system
    }
}

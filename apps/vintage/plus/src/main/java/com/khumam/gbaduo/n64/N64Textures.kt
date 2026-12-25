package com.khumam.gbaduo.n64

import android.content.Context
import android.net.Uri
import com.khumam.gbaduo.library.RomHeader
import com.khumam.gbaduo.library.TexturePackFiles
import java.io.File
import java.io.InputStream

/**
 * Custom texture packs for N64 games (GLideN64's hi-res textures). A pack is either a folder of PNG textures (the
 * Rice format most packs come in) or one GLideN64 pack file (.hts or .htc). Both are copied into the core's system
 * folder, where GLideN64 looks for them by the game's internal name (the 20 characters at 0x20 of its header):
 *  - folders: Mupen64plus/hires_texture/<NAME>/ (searched through every subfolder)
 *  - pack files: Mupen64plus/cache/<NAME>_HIRESTEXTURES.hts
 */
object N64Textures {
    private const val PREFS = "n64_textures"
    private const val KEY_LAST_NAME = "last_rom_name"

    /** The core's system folder (PlayerActivity hands the same one to the core). */
    fun systemDir(context: Context) = File(context.filesDir, "n64-system")

    private fun hiresDir(context: Context) = File(systemDir(context), "Mupen64plus/hires_texture")
    private fun cacheDir(context: Context) = File(systemDir(context), "Mupen64plus/cache")

    /** The internal name GLideN64 knows a game by, read from the first bytes of its ROM (any byte order). */
    fun internalName(header: ByteArray): String {
        val big = RomHeader.n64BigEndian(header)
        if (big.size < 0x34) return ""
        val chars = CharArray(20) { (big[0x20 + it].toInt() and 0xFF).toChar() }
        return String(chars).trimEnd(' ', '\u0000')
    }

    /** Remembered when an N64 game starts, so Settings can offer it as the pack's game. */
    fun setLastGame(context: Context, name: String) {
        if (name.isNotBlank()) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST_NAME, name).apply()
    }

    fun lastGame(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_NAME, null)

    /** One installed pack: [name] is the game's internal name; [file] the folder or pack file. */
    class Pack(val name: String, val file: File, val bytes: Long)

    fun installed(context: Context): List<Pack> {
        val folders = hiresDir(context).listFiles()?.filter { it.isDirectory }?.map { Pack(it.name, it, TexturePackFiles.size(it)) }.orEmpty()
        val files = cacheDir(context).listFiles()?.filter { it.isFile && it.name.contains("_HIRESTEXTURES.") && !it.name.endsWith(".part") }
            ?.map { Pack(it.name.substringBefore("_HIRESTEXTURES."), it, it.length()) }.orEmpty()
        return (folders + files).sortedBy { it.name }
    }

    fun remove(pack: Pack) {
        pack.file.deleteRecursively()
    }

    /**
     * Copies a pack file (.hts, .htc, or a .zip of either or of PNG textures) for game [name]. [progress] is told
     * the bytes copied so far. Returns how many files went in.
     */
    fun importFile(context: Context, uri: Uri, fileName: String, name: String, progress: (Long) -> Unit): Int {
        val lower = fileName.lowercase()
        val input = context.contentResolver.openInputStream(uri) ?: error("Couldn't open $fileName")
        return input.use { stream ->
            when {
                lower.endsWith(".hts") || lower.endsWith(".htc") -> {
                    val ext = lower.substringAfterLast('.')
                    TexturePackFiles.copy(stream, File(cacheDir(context), "${name}_HIRESTEXTURES.$ext"), 0L, progress)
                    1
                }
                lower.endsWith(".zip") -> importZip(context, stream, name, progress)
                else -> error("Pick a .hts, .htc or .zip texture pack. (A .7z or .rar pack has to be unpacked first.)")
            }
        }
    }

    /** Copies every PNG under the picked folder into the game's pack folder, keeping its subfolders. */
    fun importFolder(context: Context, tree: Uri, name: String, progress: (Long) -> Unit): Int {
        val count = TexturePackFiles.importFolder(context, tree, { place(context, name, it) }, progress)
        if (count == 0) error("No textures in that folder (.png, .hts or .htc).")
        return count
    }

    private fun importZip(context: Context, stream: InputStream, name: String, progress: (Long) -> Unit): Int {
        val count = TexturePackFiles.importZip(stream, { place(context, name, it) }, progress)
        if (count == 0) error("No textures in that zip (.png, .hts or .htc).")
        return count
    }

    /** Where the file at [path] inside a pack goes; null when it isn't a texture. */
    private fun place(context: Context, name: String, path: String): File? {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".hts") || lower.endsWith(".htc") ->
                File(cacheDir(context), "${name}_HIRESTEXTURES.${lower.substringAfterLast('.')}")
            lower.endsWith(".png") || lower.endsWith(".dds") -> File(File(hiresDir(context), name), path)
            else -> null
        }
    }
}

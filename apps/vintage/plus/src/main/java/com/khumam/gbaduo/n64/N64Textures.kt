package com.khumam.gbaduo.n64

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.khumam.gbaduo.library.RomHeader
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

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
        val folders = hiresDir(context).listFiles()?.filter { it.isDirectory }?.map { Pack(it.name, it, size(it)) }.orEmpty()
        val files = cacheDir(context).listFiles()?.filter { it.isFile && it.name.contains("_HIRESTEXTURES.") && !it.name.endsWith(".part") }
            ?.map { Pack(it.name.substringBefore("_HIRESTEXTURES."), it, it.length()) }.orEmpty()
        return (folders + files).sortedBy { it.name }
    }

    fun remove(pack: Pack) {
        pack.file.deleteRecursively()
    }

    private fun size(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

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
                    copy(stream, File(cacheDir(context), "${name}_HIRESTEXTURES.$ext"), 0L, progress)
                    1
                }
                lower.endsWith(".zip") -> importZip(context, stream, name, progress)
                else -> error("Pick a .hts, .htc or .zip texture pack. (A .7z or .rar pack has to be unpacked first.)")
            }
        }
    }

    private fun importZip(context: Context, stream: InputStream, name: String, progress: (Long) -> Unit): Int {
        val target = File(hiresDir(context), name)
        var count = 0
        var copied = 0L
        ZipInputStream(stream.buffered(256 * 1024)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val path = entry.name.replace('\\', '/')
                val lower = path.lowercase()
                // Never write outside the pack's folder, whatever the zip's paths say.
                if (path.split('/').any { it == ".." }) continue
                val out = when {
                    lower.endsWith(".hts") || lower.endsWith(".htc") ->
                        File(cacheDir(context), "${name}_HIRESTEXTURES.${lower.substringAfterLast('.')}")
                    lower.endsWith(".png") || lower.endsWith(".dds") -> File(target, path)
                    else -> null
                } ?: continue
                copied = copy(zip, out, copied, progress)
                count++
            }
        }
        if (count == 0) error("No textures in that zip (.png, .hts or .htc).")
        return count
    }

    /** Copies every PNG under the picked folder into the game's pack folder, keeping its subfolders. */
    fun importFolder(context: Context, tree: Uri, name: String, progress: (Long) -> Unit): Int {
        val target = File(hiresDir(context), name)
        val resolver = context.contentResolver
        var count = 0
        var copied = 0L
        val stack = ArrayDeque<Pair<String, String>>()   // document id, path under the pack
        stack.add(DocumentsContract.getTreeDocumentId(tree) to "")
        while (stack.isNotEmpty()) {
            val (id, prefix) = stack.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            resolver.query(children, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            ), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0)
                    val childName = cursor.getString(1) ?: continue
                    if (childName == ".." || childName.contains('/')) continue
                    if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        stack.add(childId to "$prefix$childName/")
                        continue
                    }
                    val lower = childName.lowercase()
                    val out = when {
                        lower.endsWith(".png") || lower.endsWith(".dds") -> File(target, prefix + childName)
                        lower.endsWith(".hts") || lower.endsWith(".htc") ->
                            File(cacheDir(context), "${name}_HIRESTEXTURES.${lower.substringAfterLast('.')}")
                        else -> null
                    } ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
                    resolver.openInputStream(uri)?.use { copied = copy(it, out, copied, progress) }
                    count++
                }
            }
        }
        if (count == 0) error("No textures in that folder (.png, .hts or .htc).")
        return count
    }

    private fun copy(input: InputStream, out: File, start: Long, progress: (Long) -> Unit): Long {
        out.parentFile?.mkdirs()
        val part = File(out.parentFile, out.name + ".part")
        var total = start
        var reported = start
        part.outputStream().use { output ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                total += read
                if (total - reported > 4 * 1024 * 1024) { reported = total; progress(total) }
            }
        }
        if (!part.renameTo(out)) { out.delete(); part.renameTo(out) }
        progress(total)
        return total
    }
}

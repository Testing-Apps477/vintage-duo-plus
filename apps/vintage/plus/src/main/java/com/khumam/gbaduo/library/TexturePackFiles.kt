package com.khumam.gbaduo.library

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Copies a texture pack the player picked, a .zip or a folder, into the app. The console's own code says where each
 * file goes: [place][importZip] is given its path inside the pack and returns the file to write, or null to leave it
 * out. Both return how many files went in and tell `progress` the bytes copied so far.
 */
object TexturePackFiles {

    fun importZip(stream: InputStream, place: (String) -> File?, progress: (Long) -> Unit): Int {
        var count = 0
        var copied = 0L
        ZipInputStream(stream.buffered(256 * 1024)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val path = entry.name.replace('\\', '/')
                // Never write outside the pack's folder, whatever the zip's paths say.
                if (path.split('/').any { it == ".." }) continue
                val out = place(path) ?: continue
                copied = copy(zip, out, copied, progress)
                count++
            }
        }
        return count
    }

    fun importFolder(context: Context, tree: Uri, place: (String) -> File?, progress: (Long) -> Unit): Int {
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
                    val out = place(prefix + childName) ?: continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, childId)
                    resolver.openInputStream(uri)?.use { copied = copy(it, out, copied, progress) }
                    count++
                }
            }
        }
        return count
    }

    /** Copies [input] to [out] through a .part file, so a copy cut short never looks whole. Returns [start] plus its size. */
    fun copy(input: InputStream, out: File, start: Long, progress: (Long) -> Unit): Long {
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

    fun size(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

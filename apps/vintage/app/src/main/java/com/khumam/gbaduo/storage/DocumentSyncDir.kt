package com.khumam.gbaduo.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.documentfile.provider.DocumentFile
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

/**
 * [SyncDir] over a folder picked with the system folder picker (a content:// tree).
 * Lists once and reuses the listing until something here changes, because every
 * DocumentFile lookup is a query to the provider.
 */
class DocumentSyncDir(private val context: Context, private val doc: DocumentFile) : SyncDir {

    private class Child(val file: DocumentFile, val entry: SyncEntry)

    private var cache: Map<String, Child>? = null

    private fun children(): Map<String, Child> = cache ?: list().also { cache = it }
    private fun find(name: String): DocumentFile? = children()[name]?.file
    private fun changed() { cache = null }

    /** Names, sizes and times come from one query: asking each DocumentFile is several queries a file. */
    private fun list(): Map<String, Child> {
        val details = runCatching { details() }.getOrDefault(emptyMap())
        val out = LinkedHashMap<String, Child>()
        for (f in doc.listFiles()) {
            val entry = details[DocumentsContract.getDocumentId(f.uri)]
                ?: f.name?.let { SyncEntry(it, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified()) }
                ?: continue
            out.putIfAbsent(entry.name, Child(f, entry))
        }
        return out
    }

    /** Each child by document id. */
    private fun details(): Map<String, SyncEntry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(doc.uri, DocumentsContract.getDocumentId(doc.uri))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val out = HashMap<String, SyncEntry>()
        context.contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val isDir = c.getString(2) == Document.MIME_TYPE_DIR
                out[c.getString(0)] = SyncEntry(name, isDir, if (isDir) 0 else c.getLong(3), c.getLong(4))
            }
        }
        return out
    }

    override fun entries(): List<SyncEntry> = children().values.map { it.entry }

    override fun entry(name: String): SyncEntry? = children()[name]?.entry

    override fun subdir(name: String, create: Boolean): SyncDir? {
        find(name)?.takeIf { it.isDirectory }?.let { return DocumentSyncDir(context, it) }
        if (!create) return null
        val made = doc.createDirectory(name) ?: return null
        changed()
        return DocumentSyncDir(context, made)
    }

    override fun openRead(name: String): InputStream {
        val f = find(name) ?: throw FileNotFoundException(name)
        return context.contentResolver.openInputStream(f.uri) ?: throw FileNotFoundException(name)
    }

    override fun openWrite(name: String): OutputStream {
        // application/octet-stream: providers keep the name as given (no extension added).
        val f = find(name) ?: doc.createFile(MIME, name)?.also { changed() } ?: throw FileNotFoundException("can't create $name")
        if (f.name != name) {
            // A provider that renamed it anyway (e.g. "name (1)"): don't write somewhere unexpected.
            f.delete()
            changed()
            throw FileNotFoundException("provider renamed $name to ${f.name}")
        }
        changed() // its size and time are about to change
        return context.contentResolver.openOutputStream(f.uri, "wt") ?: throw FileNotFoundException(name)
    }

    override fun rename(from: String, to: String): Boolean {
        if (find(to) != null) return false
        val f = find(from) ?: return false
        val ok = f.renameTo(to)
        changed()
        return ok
    }

    override fun delete(name: String): Boolean {
        val f = find(name) ?: return true
        val ok = f.delete()
        changed()
        return ok
    }

    companion object {
        private const val MIME = "application/octet-stream"

        /** Like [open] for a folder only read from (no write access needed). */
        fun openReadOnly(context: Context, treeUri: Uri): DocumentSyncDir? {
            val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return null
            if (!root.exists() || !root.isDirectory) return null
            return DocumentSyncDir(context, root)
        }

        /** The picked tree, or null when it can't be reached (permission gone, SD card out). */
        fun open(context: Context, treeUri: Uri): DocumentSyncDir? {
            val root = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull() ?: return null
            if (!root.exists() || !root.isDirectory || !root.canWrite()) return null
            return DocumentSyncDir(context, root)
        }
    }
}

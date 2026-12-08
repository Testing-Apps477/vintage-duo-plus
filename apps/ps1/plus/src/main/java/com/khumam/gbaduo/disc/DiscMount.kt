package com.khumam.gbaduo.disc

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * A PlayStation game's files where the core (and the app's own disc reader) can open them by path.
 *
 * The library's folders are Storage Access Framework documents, which have no paths, and a disc is
 * more than one file: a .cue names its track files, an .m3u its discs, and the core looks for a
 * LibCrypt `.sbi` beside the image. So each file the game needs is opened once, and a folder in the
 * app's cache gets a link per file, under the file's own name, to the open descriptor
 * (`/proc/self/fd/N`): no copy, no storage permission. The links work while this mount is open; close
 * it once the core has let go of the game.
 *
 * A disc set the library grouped ([DiscFiles.select]) gets an .m3u written here, so the core can swap
 * between its discs.
 */
class DiscMount private constructor(
    /** This session's folder: the links, and anything else the session lays out for the core (see Bios.linkInto). */
    val dir: File,
    private val descriptors: List<ParcelFileDescriptor>,
) : Closeable {

    /** The file to give the core: the game's own, or the playlist written for a disc set. */
    lateinit var path: String
        private set

    /** The first disc's file, for reading the serial. */
    lateinit var firstDisc: String
        private set

    /** The game as the library lists it. */
    lateinit var listed: DiscFiles.Listed
        private set

    @Volatile private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        descriptors.forEach { runCatching { it.close() } }
        dir.deleteRecursively()
    }

    /** One file of the game's folder. */
    class FolderFile(val name: String, val uri: Uri)

    companion object {
        /** Links beyond this many are left out: a folder of loose files shouldn't use up the app's descriptors. */
        private const val MAX_FILES = 64

        /**
         * Lays out the game whose file is [uri] (named [fileName]), with the other files of its folder when
         * the library's folder grant reaches them. Blocking: call off the main thread. Throws IOException.
         */
        fun open(context: Context, uri: Uri, fileName: String): DiscMount {
            val resolver = context.contentResolver
            val place = locate(resolver, uri)
            val folder = place?.let { list(resolver, it.tree, it.parent) }
            val own = folder ?: listOf(FolderFile(fileName, uri))
            // A disc set split over folders side by side ("Game (Disc 1)/", "Game (Disc 2)/"): the other discs too.
            val others = if (place != null && DiscFiles.discNumber(fileName) != null) siblingDiscs(resolver, place, fileName) else emptyList()
            val files = own + others.filter { other -> own.none { it.name.equals(other.name, true) } }
            val byLower = files.associateBy { it.name.lowercase() }
            val read: (String) -> String? = { name ->
                byLower[name.lowercase()]?.let { file ->
                    runCatching { resolver.openInputStream(file.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                }
            }
            val listed = DiscFiles.select(files.map { it.name }, read)
                .firstOrNull { it.fileName.equals(fileName, true) || it.discs.any { d -> d.equals(fileName, true) } }
                ?: DiscFiles.Listed(fileName, listOf(fileName), DiscFiles.stem(fileName))

            // Which files to link: the game's, its discs', every file their sheets name, and anything named like them.
            val wanted = LinkedHashSet<String>()
            fun want(name: String) {
                val file = byLower[name.lowercase()] ?: return
                if (!wanted.add(file.name)) return
                if (DiscFiles.extension(file.name) in setOf("cue", "toc")) read(file.name)?.let(DiscFiles::sheetFiles)?.forEach(::want)
                if (DiscFiles.extension(file.name) == "m3u") read(file.name)?.let(DiscFiles::playlistEntries)?.forEach { want(it.substringAfterLast('/')) }
            }
            want(listed.fileName)
            listed.discs.forEach(::want)
            val stems = wanted.map { DiscFiles.stem(it).lowercase() }
            files.filter { f -> stems.any { f.name.lowercase().startsWith(it) } && !DiscFiles.isDisc(f.name) }.forEach { want(it.name) }
            if (wanted.isEmpty()) wanted += fileName

            val root = File(context.cacheDir, "discs").apply { mkdirs() }
            // Sessions that ended without closing (the app was killed) leave their links behind.
            val stale = System.currentTimeMillis() - STALE_MS
            root.listFiles()?.filter { it.lastModified() < stale }?.forEach { it.deleteRecursively() }
            val dir = File(root, UUID.randomUUID().toString())
            if (!dir.mkdirs()) throw IOException("Could not make ${dir.path}")
            val descriptors = ArrayList<ParcelFileDescriptor>()
            try {
                for (name in wanted.take(MAX_FILES)) {
                    val file = byLower[name.lowercase()] ?: if (name.equals(fileName, true)) FolderFile(fileName, uri) else continue
                    val descriptor = resolver.openFileDescriptor(file.uri, "r") ?: throw IOException("Could not open ${file.name}")
                    descriptors += descriptor
                    Os.symlink("/proc/self/fd/${descriptor.fd}", File(dir, file.name).path)
                }
                val mount = DiscMount(dir, descriptors)
                mount.listed = listed
                if (listed.grouped) {
                    val playlist = File(dir, DiscFiles.title(listed.fileName).replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".m3u")
                    playlist.writeText(DiscFiles.playlist(listed.discs))
                    mount.path = playlist.path
                } else {
                    mount.path = File(dir, (byLower[listed.fileName.lowercase()]?.name ?: fileName)).path
                }
                mount.firstDisc = if (listed.grouped) File(dir, listed.discs.first()).path else mount.path
                return mount
            } catch (e: Exception) {
                descriptors.forEach { runCatching { it.close() } }
                dir.deleteRecursively()
                throw if (e is IOException) e else IOException(e)
            }
        }

        /** A session folder this old is left over: no session lasts two days. */
        private const val STALE_MS = 48L * 60 * 60 * 1000

        /** Where a library document is: its tree, its folder and that folder's parent (null at the tree's top). */
        class Place(val tree: Uri, val parent: String, val grandparent: String?)

        fun locate(resolver: ContentResolver, uri: Uri): Place? = runCatching {
            if (!DocumentsContract.isTreeUri(uri)) return null
            val treeId = DocumentsContract.getTreeDocumentId(uri)
            val tree = DocumentsContract.buildTreeDocumentUri(uri.authority, treeId)
            val docId = DocumentsContract.getDocumentId(uri)
            val path = runCatching { DocumentsContract.findDocumentPath(resolver, uri)?.path }.getOrNull()
            if (path != null && path.size >= 2) {
                return Place(tree, path[path.size - 2], if (path.size >= 3) path[path.size - 3] else null)
            }
            // Storage documents are named by path ("primary:PS1/Game/Game.cue"): the folders are its prefixes.
            val parent = docId.substringBeforeLast('/', "").takeIf { it.isNotEmpty() && docId.contains('/') } ?: return null
            val grandparent = parent.substringBeforeLast('/', "").takeIf { it.isNotEmpty() && parent.contains('/') && it.length >= treeId.length }
            Place(tree, parent, grandparent)
        }.getOrNull()

        /** The files ([dirs] false) or folders ([dirs] true) in folder [folderId] of [tree]; null when it can't be listed. */
        fun list(resolver: ContentResolver, tree: Uri, folderId: String, dirs: Boolean = false): List<FolderFile>? = runCatching {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE)
            val out = ArrayList<FolderFile>()
            resolver.query(children, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if ((c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) != dirs) continue
                    out += FolderFile(name, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                }
            } ?: return null
            out
        }.getOrNull()

        /** The files of the folder holding [uri], when it is a document of a granted folder (the library's); null for a file shared on its own. */
        fun folderOf(resolver: ContentResolver, uri: Uri): List<FolderFile>? =
            locate(resolver, uri)?.let { list(resolver, it.tree, it.parent) }

        /** Folders beside this one looked through for a game's other discs, at most. */
        private const val MAX_SIBLING_FOLDERS = 8

        /**
         * The files of the folders beside [place]'s that hold the other discs of [fileName]'s game: folders whose
         * name has the game's title in it ("Final Fantasy VII (USA) (Disc 2)"), holding a disc of the same title.
         */
        fun siblingDiscs(resolver: ContentResolver, place: Place, fileName: String): List<FolderFile> {
            val grandparent = place.grandparent ?: return emptyList()
            val title = DiscFiles.title(fileName).lowercase()
            val ext = DiscFiles.extension(fileName)
            val folders = list(resolver, place.tree, grandparent, dirs = true).orEmpty()
                .filter { DocumentsContract.getDocumentId(it.uri) != place.parent }
                .filter { folder -> folder.name.lowercase().let { it.contains(title) || DiscFiles.title(it) == title } }
                .take(MAX_SIBLING_FOLDERS)
            val out = ArrayList<FolderFile>()
            for (folder in folders) {
                val files = list(resolver, place.tree, DocumentsContract.getDocumentId(folder.uri)).orEmpty()
                val hasDisc = files.any { f ->
                    DiscFiles.extension(f.name) == ext && DiscFiles.discNumber(f.name) != null && DiscFiles.title(f.name).lowercase() == title
                }
                if (hasDisc) out += files
            }
            return out
        }
    }
}

package desktop

import android.content.Context
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** The menu of the window there is, the library's or the game's: set by each. */
object Menus {
    var open: (MenuPage?) -> Unit = {}
    var current: () -> MenuPage? = { null }
}

/** Windows' own file window, or with a controller, which can't use that one, our own. */
fun pickFile(title: String, onPicked: (File) -> Unit) {
    if (LastUsed.now == LastUsed.CONTROLLER) return FilePages(title, files = true, folders = false, onPicked).show()
    val dialog = FileDialog(null as Frame?, title).apply { isAlwaysOnTop = true; isVisible = true }
    dialog.files.firstOrNull()?.let(onPicked)
}

/** The same for a folder. */
fun chooseFolder(title: String, onPicked: (File) -> Unit) {
    if (LastUsed.now == LastUsed.CONTROLLER) return FilePages(title, files = false, folders = true, onPicked).show()
    val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = title }
    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) onPicked(chooser.selectedFile)
}

/** A texture pack's file or folder, copied in by [install], which returns how many files went in. */
fun pickTexturePack(title: String, install: (File) -> Int) {
    fun copy(picked: File) {
        android.widget.Toast.show("Copying the texture pack…")
        thread(isDaemon = true) {
            val result = runCatching { "${install(picked)} files added. They show when the game starts again." }.getOrElse { it.message ?: "That didn't work." }
            SwingUtilities.invokeLater { android.widget.Toast.show(result) }
        }
    }
    if (LastUsed.now == LastUsed.CONTROLLER) return FilePages("Texture pack for $title", files = true, folders = true, ::copy).show()
    val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES; dialogTitle = "Texture pack for $title" }
    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) copy(chooser.selectedFile)
}

/** Going through the PC's folders as menu pages, for a controller. Starts in the folder of the last time. */
private class FilePages(private val title: String, private val files: Boolean, private val folders: Boolean, private val onPicked: (File) -> Unit) {
    private val prefs = AppFiles.context.getSharedPreferences("files", Context.MODE_PRIVATE)
    /** What was open before, to go back to. */
    private val before = Menus.current()

    fun show() = prefs.getString("last", null)?.let(::File)?.takeIf { it.isDirectory }.let(::open)

    /** [folder] null is the start: the drives and the usual folders. [from]: the one just left, to stay on. */
    private fun open(folder: File?, from: File? = null) {
        val inside = if (folder == null) places() else folder.listFiles().orEmpty().filter { !it.isHidden && (files || it.isDirectory) }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        val top = ArrayList<Pair<String, () -> Unit>>()
        if (folder != null && folders) top += "Use this folder" to { picked(folder, folder) }
        if (folder != null) top += "Up one folder" to { up(folder) }
        val rows = top + inside.map { file ->
            val name = file.name.ifEmpty { file.path }
            (if (file.isDirectory) "$name  ›" else name) to { if (file.isDirectory) open(file) else picked(file, file.parentFile) }
        } + ("Cancel" to { Menus.open(before) })
        val at = inside.indexOf(from).let { if (it >= 0) top.size + it else if (inside.isEmpty()) 0 else top.size }
        Menus.open(MenuPage(title, rows, at, { if (folder == null) Menus.open(before) else up(folder) }, folder?.path ?: "Where is it?"))
    }

    private fun up(folder: File) {
        val parent = folder.parentFile?.takeIf { folder !in places() }
        open(parent, folder)
    }

    private fun places(): List<File> {
        val home = File(System.getProperty("user.home"))
        return listOf("Downloads", "Desktop", "Documents").map { File(home, it) }.filter { it.isDirectory } + home + File.listRoots().orEmpty()
    }

    private fun picked(file: File, folder: File) {
        prefs.edit().putString("last", folder.path).apply()
        Menus.open(before)
        onPicked(file)
    }
}

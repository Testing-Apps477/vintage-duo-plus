package desktop

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** Windows' own file window. */
fun pickFile(title: String, onPicked: (File) -> Unit) {
    val dialog = FileDialog(null as Frame?, title).apply { isAlwaysOnTop = true; isVisible = true }
    dialog.files.firstOrNull()?.let(onPicked)
}

/** A texture pack's file or folder, copied in by [install], which returns how many files went in. */
fun pickTexturePack(title: String, install: (File) -> Int) {
    val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES; dialogTitle = "Texture pack for $title" }
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
    android.widget.Toast.show("Copying the texture pack…")
    thread(isDaemon = true) {
        val result = runCatching { "${install(chooser.selectedFile)} files added. They show when the game starts again." }.getOrElse { it.message ?: "That didn't work." }
        SwingUtilities.invokeLater { android.widget.Toast.show(result) }
    }
}

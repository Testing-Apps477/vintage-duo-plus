package desktop

import android.net.Uri
import com.khumam.gbaduo.achievements.HardcoreMode
import com.khumam.gbaduo.achievements.RetroAchievements
import com.khumam.gbaduo.disc.Bios
import com.khumam.gbaduo.ds.DsBios
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeLibs
import java.io.File

/** The library's settings: what holds for every game. Each game's own are in its menu while it runs. */
class Settings(private val open: (MenuPage?) -> Unit, private val say: (String) -> Unit, private val foldersChanged: () -> Unit) {
    private val context = AppFiles.context

    fun show() = page(0)

    private fun page(row: Int) {
        // Signing in needs one of the consoles' libraries; games run in programs of their own.
        val ready = runCatching { NativeLibs.load(Console.NES); RetroAchievements.init(context) }.isSuccess
        val hardcore = HardcoreMode.enabled(context)
        val user = RetroAchievements.storedUsername
        open(MenuPage("Settings", listOfNotNull(
            ("RetroAchievements: ${user ?: "sign in"}" to { if (user == null) signIn() else signedIn(user) }).takeIf { ready },
            "Hardcore mode: ${if (hardcore) "on" else "off"}" to { HardcoreMode.setEnabled(context, !hardcore); page(if (ready) 1 else 0) },
            "PlayStation BIOS: ${Bios.list(context).size.let { if (it == 0) "built-in" else "$it added" }}" to ::bios,
            "DS BIOS and firmware: ${DsBios.Part.entries.count { DsBios.file(context, it) != null }.let { if (it == 0) "built-in" else "$it of 3 added" }}" to ::dsBios,
            "Game folders" to ::folders,
            "Done" to { open(null) },
        ), row, { open(null) }, "Hardcore mode earns hardcore points and turns off save states, rewind, cheats and packs that change the game."))
    }

    private fun signIn() = open(signInPage(open, ::show, ::show))

    private fun signedIn(user: String) = open(MenuPage("RetroAchievements", listOf(
        "Sign out" to { RetroAchievements.logout(); show() }, "Back" to ::show), 1, ::show, "Signed in as $user."))

    private fun bios() {
        val files = Bios.list(context)
        open(MenuPage("PlayStation BIOS", listOf("Add a BIOS file" to { pickFile("Choose a PlayStation BIOS") { file -> run { Bios.import(context, Uri(file)) }; bios() } }) +
            files.map { "Remove ${it.name}" to { Bios.remove(it); bios() } } + ("Back" to ::show), 0, ::show,
            "Games start without one. A real BIOS from your own console is a little more accurate."))
    }

    private fun dsBios(): Unit = open(MenuPage("DS BIOS and firmware", listOf(
        "Add a file" to { pickFile("Choose bios7.bin, bios9.bin or firmware.bin") { file -> run { say("${DsBios.import(context, Uri(file)).label} added") }; dsBios() } }) +
        DsBios.Part.entries.filter { DsBios.file(context, it) != null }.map { "Remove ${it.label}" to { DsBios.remove(context, it); dsBios() } } + ("Back" to ::show), 0, ::show,
        "Games start without them."))

    private fun folders(): Unit = open(MenuPage("Game folders", Library.folders.map { folder -> "Remove ${folder.path}" to { Library.folders -= folder; foldersChanged(); folders() } } +
        ("Back" to ::show), 0, ::show, "Removing a folder only takes it off the list. The files stay."))

    private fun run(action: () -> Unit) { runCatching(action).onFailure { say(it.message ?: "That didn't work.") } }
}

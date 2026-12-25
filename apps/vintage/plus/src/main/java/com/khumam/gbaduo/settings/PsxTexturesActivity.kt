package com.khumam.gbaduo.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.khumam.gbaduo.R
import com.khumam.gbaduo.disc.PsxTextures
import com.khumam.gbaduo.library.ui.Pixel

/**
 * PS1 texture packs: the player adds a pack (a folder or .zip of PNGs, named as "Dump textures" or DuckStation names
 * them), which is copied into the app under its game's serial. Opened from Settings or from the PS1 menu in game,
 * which passes the running game's serial.
 */
class PsxTexturesActivity : TexturePacksPage() {

    override val copy get() = running
    override val gameName: String? get() = intent.getStringExtra(EXTRA_SERIAL)?.takeIf { it.isNotBlank() }

    override val nameQuestion get() = NameQuestion(
        "The serial on the game's disc, which DuckStation packs are named after. Start the game once and this fills in by itself. For a game on several discs, the first disc's is enough.",
        "SCUS-94163", PsxTextures.lastGame(this))

    override fun parseName(typed: String): String? = PsxTextures.serial(typed)

    override fun addedHint() = " Quit the game and open it again to see it."

    override fun importPack(context: Context, uri: Uri, fileName: String?, name: String, progress: (Long) -> Unit): Int =
        if (fileName == null) PsxTextures.importFolder(context, uri, name, progress)
        else PsxTextures.importFile(context, uri, fileName, name, progress)

    override fun render() {
        page("PS1 texture packs")
        progressNote()
        val first = menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack file",
            "A .zip of PNG textures. It's copied into the app.") { pickFile() }.first
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack folder",
            "A folder of PNG textures: a DuckStation pack, or your own edits of what Dump textures saved.") { pickFolder() }
        note("Packs need the SwanStation emulator. A game with a pack moves to it by itself the next time it starts, unless " +
            "you picked an emulator for it (PS1 performance in the quick menu). Its memory card and achievements stay, but save " +
            "states made on PCSX ReARMed only load there." +
            "\n\nDuckStation packs work, except pictures named \"texpage\". A .7z or .rar pack has to be unpacked first." +
            (gameName?.let { "\n\nThe game running now is $it." } ?: ""))
        for (pack in PsxTextures.installed(this)) {
            menuCard(R.drawable.ic_save, Pixel.PURPLE_LIGHT, pack.serial, "${pack.bytes / (1024 * 1024)} MB · tap to remove") {
                confirmRemove(pack.serial) { PsxTextures.remove(pack) }
            }
        }
        focusFirst(first)
    }

    companion object {
        private val running = PackCopy()
        private const val EXTRA_SERIAL = "serial"

        fun open(context: Context, serial: String?) {
            context.startActivity(Intent(context, PsxTexturesActivity::class.java).putExtra(EXTRA_SERIAL, serial))
        }
    }
}

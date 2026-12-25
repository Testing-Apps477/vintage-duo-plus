package com.khumam.gbaduo.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.khumam.gbaduo.R
import com.khumam.gbaduo.library.ui.Pixel
import com.khumam.gbaduo.n64.N64Settings
import com.khumam.gbaduo.n64.N64Textures

/**
 * N64 texture packs: the player adds a pack (a folder of PNGs, a .hts or .htc file, or a .zip of them), which is
 * copied into the app for the game it belongs to. Opened from Settings or from the N64 menu in game, which passes
 * the running game's internal name.
 */
class N64TexturesActivity : TexturePacksPage() {

    override val copy get() = running
    override val gameName: String? get() = intent.getStringExtra(EXTRA_GAME_NAME)?.takeIf { it.isNotBlank() }

    override val nameQuestion get() = NameQuestion(
        "The game's internal name, as the pack's folder is usually named. Start the game once and this fills in by itself, or add the pack from the game's N64 menu.",
        "THE LEGEND OF ZELDA", N64Textures.lastGame(this))

    override fun parseName(typed: String): String? = typed.takeIf { it.isNotEmpty() && !it.contains('/') }

    override fun addedHint() =
        if (N64Settings.renderer(this) == "parallel") " Switch Renderer to GLideN64 to use it." else " Restart the game to see it."

    override fun importPack(context: Context, uri: Uri, fileName: String?, name: String, progress: (Long) -> Unit): Int =
        if (fileName == null) N64Textures.importFolder(context, uri, name, progress)
        else N64Textures.importFile(context, uri, fileName, name, progress)

    override fun render() {
        page("N64 texture packs")
        progressNote()
        if (N64Settings.renderer(this) == "parallel") {
            menuCard(R.drawable.ic_settings, Pixel.CORAL, "Texture packs need Renderer: GLideN64",
                "The renderer now is ParaLLEl-RDP, which can't load them. Tap to switch to GLideN64 (on the next game start).") {
                N64Settings.set(this, N64Settings.RENDERER, N64Settings.RENDERER.choices.first { it.id == "gliden64" })
                render()
            }
        }
        val on = N64Settings.current(this, N64Settings.TEXTURES).id == "on"
        val toggle = menuCard(R.drawable.ic_settings, Pixel.MINT, "Use texture packs",
            if (on) "On: a game's pack is loaded when the game starts" else "Off: games use their own textures") {
            N64Settings.set(this, N64Settings.TEXTURES, N64Settings.TEXTURES.choices.first { it.id == if (on) "off" else "on" })
            render()
        }.first
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack file",
            "A .hts or .htc file, or a .zip of PNG textures. It's copied into the app.") { pickFile() }
        menuCard(R.drawable.ic_folders, Pixel.YELLOW, "Add a pack folder",
            "A folder of PNG textures (often named like the game, e.g. THE LEGEND OF ZELDA).") { pickFolder() }
        note("Packs load when the game starts, so restart the game after adding one. Big packs take a while to copy " +
            "and the first start with them is slower. A .7z or .rar pack has to be unpacked first." +
            (gameName?.let { "\n\nThe game running now is \"$it\"." } ?: ""))
        for (pack in N64Textures.installed(this)) {
            menuCard(R.drawable.ic_save, Pixel.PURPLE_LIGHT, pack.name,
                "${pack.bytes / (1024 * 1024)} MB · ${if (pack.file.isDirectory) "PNG folder" else pack.file.extension + " file"} · tap to remove") {
                confirmRemove(pack.name) { N64Textures.remove(pack) }
            }
        }
        focusFirst(toggle)
    }

    companion object {
        private val running = PackCopy()
        const val EXTRA_GAME_NAME = "game_name"

        fun open(context: Context, gameName: String?) {
            context.startActivity(Intent(context, N64TexturesActivity::class.java).putExtra(EXTRA_GAME_NAME, gameName))
        }
    }
}

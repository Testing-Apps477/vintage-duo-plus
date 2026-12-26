package com.khumam.gbaduo.settings

import android.content.Context
import android.net.Uri
import com.khumam.gbaduo.disc.PsxTextures
import com.khumam.gbaduo.n64.N64Textures
import desktop.pickTexturePack

/** The phone app's texture pack pages: on the PC, a window to pick the pack's file for the game that is running. */
object N64TexturesActivity {
    fun open(context: Context, game: String?) {
        val name = game ?: return
        pickTexturePack("$name (.hts, .htc, .zip or a folder of pictures)") { file ->
            if (file.isDirectory) N64Textures.importFolder(context, Uri(file), name) {}
            else N64Textures.importFile(context, Uri(file), file.name, name) {}
        }
    }
}

object PsxTexturesActivity {
    fun open(context: Context, serial: String?) {
        val game = serial?.takeIf { it.isNotBlank() } ?: return
        pickTexturePack("$game (.zip or a folder of pictures)") { file ->
            if (file.isDirectory) PsxTextures.importFolder(context, Uri(file), game) {}
            else PsxTextures.importFile(context, Uri(file), file.name, game) {}
        }
    }
}

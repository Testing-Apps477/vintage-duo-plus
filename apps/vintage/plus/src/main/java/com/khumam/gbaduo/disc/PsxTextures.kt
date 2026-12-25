package com.khumam.gbaduo.disc

import android.content.Context
import android.net.Uri
import com.khumam.gbaduo.library.TexturePackFiles
import java.io.File
import kotlin.math.abs

/**
 * Custom texture packs for PS1 games: folders of pictures named the way "Dump textures" names them, or the way
 * DuckStation does. Each is copied into the app under its game's serial ("SCUS-94163"), and loaded when that game
 * runs on SwanStation (see [PsxEmulator]).
 */
object PsxTextures {
    private const val PREFS = "psx_textures"
    private const val KEY_LAST_SERIAL = "last_serial"

    /** A set's discs have serials next to each other; the pack is usually named after the first. */
    private const val DISCS_APART = 2

    private val PICTURES = setOf("png", "jpg", "tga", "bmp")
    private val SERIAL = Regex("([A-Z]{4})[-_ ]?(\\d{3})\\.?(\\d{2})")

    private fun root(context: Context) = File(context.filesDir, "psx-textures")

    /** Where a pack for [serial] goes. */
    fun dir(context: Context, serial: String) = File(root(context), serial)

    /** [text] as a serial: "scus 94163" and "SCUS_941.63" are "SCUS-94163"; null when it isn't one. */
    fun serial(text: String): String? =
        SERIAL.matchEntire(text.trim().uppercase())?.let { "${it.groupValues[1]}-${it.groupValues[2]}${it.groupValues[3]}" }

    class Pack(val serial: String, val dir: File, val bytes: Long)

    fun installed(context: Context): List<Pack> = root(context).listFiles().orEmpty().filter { it.isDirectory }
        .map { Pack(it.name, it, TexturePackFiles.size(it)) }.sortedBy { it.serial }

    fun remove(pack: Pack) {
        pack.dir.deleteRecursively()
    }

    /** The pack for the game with [serial], or for another disc of the same game; null without one. */
    fun packFor(context: Context, serial: String): File? =
        closest(serial, root(context).listFiles().orEmpty().filter { it.isDirectory }.map { it.name })?.let { dir(context, it) }

    internal fun closest(serial: String, packs: List<String>): String? {
        fun number(s: String) = s.substringAfter('-', "").toIntOrNull()
        val own = number(serial) ?: return packs.firstOrNull { it == serial }
        return packs.filter { it.substringBefore('-') == serial.substringBefore('-') }
            .mapNotNull { pack -> number(pack)?.let { pack to abs(it - own) } }
            .filter { it.second <= DISCS_APART }.minByOrNull { it.second }?.first
    }

    /** Remembered when a PS1 game starts, so Settings can offer it as the pack's game. */
    fun setLastGame(context: Context, serial: String) {
        if (serial.isNotBlank()) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST_SERIAL, serial).apply()
    }

    fun lastGame(context: Context): String? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST_SERIAL, null)

    /** Copies a .zip of pictures for [serial]. Returns how many files went in. */
    fun importFile(context: Context, uri: Uri, fileName: String, serial: String, progress: (Long) -> Unit): Int {
        if (!fileName.lowercase().endsWith(".zip")) error("Pick a .zip texture pack. (A .7z or .rar pack has to be unpacked first.)")
        val input = context.contentResolver.openInputStream(uri) ?: error("Couldn't open $fileName")
        val count = input.use { TexturePackFiles.importZip(it, { path -> place(context, serial, path) }, progress) }
        if (count == 0) error("No textures in that zip (.png).")
        return count
    }

    /** Copies every picture under the picked folder. Returns how many files went in. */
    fun importFolder(context: Context, tree: Uri, serial: String, progress: (Long) -> Unit): Int {
        val count = TexturePackFiles.importFolder(context, tree, { path -> place(context, serial, path) }, progress)
        if (count == 0) error("No textures in that folder (.png).")
        return count
    }

    private fun place(context: Context, serial: String, path: String): File? =
        if (wanted(path)) File(dir(context, serial), path) else null

    /** The pictures, and DuckStation's config.yaml, which can name one picture for several textures. */
    internal fun wanted(path: String): Boolean {
        val name = path.substringAfterLast('/').lowercase()
        return !path.startsWith("__MACOSX/") && (name == "config.yaml" || name.substringAfterLast('.', "") in PICTURES)
    }
}

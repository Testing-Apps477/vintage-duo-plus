package com.khumam.gbaduo.disc

import android.content.Context
import android.os.Environment
import android.widget.Toast
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import java.io.File

/**
 * "Dump textures": while it's on, the PS1 core saves every picture a game draws with as a PNG file (see
 * psxcore/jni/texdump.c), in a folder a PC can reach: Download/Vintage Duo Plus/PS1 textures/<serial>. It stays
 * on until it's turned off, and slows a game a little (threaded rendering is off meanwhile).
 */
object PsxTextureDump {
    const val AVAILABLE = true
    private const val PREFS = "psx_texture_dump"
    private const val KEY_ON = "on"
    private const val PLACE = "Vintage Duo Plus/PS1 textures"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        PsxSettings.apply(context)
        Toast.makeText(context, if (on) "Saving textures to ${place(context)}. Only pictures the game loads from now on are caught, " +
            "so restart the game to get everything." else "Texture dump off.", Toast.LENGTH_LONG).show()
    }

    private fun shared() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), PLACE)

    /** The folder every game's own folder goes in: in Download, which needs no permission, or the app's own files. */
    fun folder(context: Context): File {
        val folder = shared().takeIf { it.isDirectory || it.mkdirs() }
            ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "PS1 textures").apply { mkdirs() }
        // Keeps thousands of textures out of the photo gallery.
        runCatching { File(folder, ".nomedia").createNewFile() }
        return folder
    }

    /** [folder] the way the player would look for it. */
    fun place(context: Context): String {
        val folder = folder(context)
        return if (folder == shared()) "Download/$PLACE" else folder.absolutePath
    }

    /** The quick menu's row, with how many are saved while a game runs. */
    fun label(context: Context): String {
        if (!isOn(context)) return "Dump textures: Off"
        val count = if (NativeLibs.loaded == Console.PSX) NativeCore.textureDumpCount() else 0
        return if (count < 0) "Dump textures: On (can't write files)" else "Dump textures: On ($count saved)"
    }
}

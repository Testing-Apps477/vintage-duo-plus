package com.khumam.gbaduo.disc

import android.content.Context
import java.io.File

/** Saving a game's textures is the phone app's: the PC's PCSX ReARMed is built without it. */
object PsxTextureDump {
    const val AVAILABLE = false
    fun isOn(context: Context) = false
    fun set(context: Context, on: Boolean) = Unit
    fun folder(context: Context): File = context.filesDir
    fun label(context: Context) = ""
}

package com.khumam.gbaduo.psp

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * The files PPSSPP reads as it runs (its replacement fonts, game compatibility list and texts). They come as the app's
 * assets, which the core can't open by path, so they are copied out once for each version of the app.
 */
object PspSystem {
    private const val ASSETS = "psp"

    /** The folder the core gets as its system folder (it holds `PPSSPP/`). Blocking. */
    fun dir(context: Context): File {
        val dir = File(context.filesDir, "psp/system")
        val version = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        val marker = File(dir, "installed.txt")
        if (runCatching { marker.readText() }.getOrNull() == version) return dir
        dir.deleteRecursively()
        if (!dir.mkdirs()) throw IOException("Could not make ${dir.path}")
        copy(context, ASSETS, dir)
        marker.writeText(version)
        return dir
    }

    private fun copy(context: Context, from: String, to: File) {
        val children = context.assets.list(from).orEmpty()
        if (children.isEmpty()) {
            context.assets.open(from).use { input -> to.outputStream().use { input.copyTo(it) } }
            return
        }
        to.mkdirs()
        children.forEach { copy(context, "$from/$it", File(to, it)) }
    }
}

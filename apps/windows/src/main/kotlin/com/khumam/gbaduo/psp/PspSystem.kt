package com.khumam.gbaduo.psp

import android.content.Context
import com.khumam.gbaduo.BuildConfig
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/** The files PPSSPP reads as it runs (its fonts, compatibility list and texts), copied out of the program once per version. */
object PspSystem {
    fun dir(context: Context): File {
        val dir = File(context.filesDir, "psp/system")
        val marker = File(dir, "installed.txt")
        if (runCatching { marker.readText() }.getOrNull() == BuildConfig.VERSION_NAME) return dir
        dir.deleteRecursively()
        if (!dir.mkdirs()) throw IOException("Could not make ${dir.path}")
        ZipInputStream(context.assets.open("psp-system.zip").buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(dir, entry.name)
                if (entry.isDirectory) out.mkdirs() else { out.parentFile.mkdirs(); out.outputStream().use { zip.copyTo(it) } }
            }
        }
        marker.writeText(BuildConfig.VERSION_NAME)
        return dir
    }
}

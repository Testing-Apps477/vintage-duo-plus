package com.khumam.gbaduo.psp

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.emu.NativeDisc

/** The PSP game in the file at [uri], or null when it is a PS1 game (or can't be read). Blocking: a few small reads. */
fun PspDisc.open(context: Context, uri: Uri, fileName: String): PspDisc.Info? {
    if (!maybePsp(fileName)) return null
    // Only the PSP has .cso files, so one that can't be read is still a PSP game.
    val fallback = if (DiscFiles.extension(fileName) == "cso") PspDisc.Info("", "") else null
    return runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { file -> read(file, fileName) }
    }.getOrNull() ?: fallback
}

private fun read(file: ParcelFileDescriptor, fileName: String): PspDisc.Info? {
    if (DiscFiles.extension(fileName) == "chd") {
        val handle = NativeDisc.chdOpen("/proc/self/fd/${file.fd}")
        if (handle == 0L) return null
        try {
            return PspDisc.iso(object : PspDisc.Source {
                override fun read(position: Long, out: ByteArray, offset: Int, length: Int) =
                    NativeDisc.chdRead(handle, position, out, offset, length)
            })
        } finally {
            NativeDisc.chdClose(handle)
        }
    }
    return PspDisc.identify(object : PspDisc.Source {
        override fun read(position: Long, out: ByteArray, offset: Int, length: Int) =
            Os.pread(file.fileDescriptor, out, offset, length, position)
    })
}

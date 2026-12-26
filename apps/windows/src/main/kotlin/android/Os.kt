package android.system

import java.io.File

object Os {
    /** A copy: Windows lets only administrators make links. */
    fun symlink(from: String, to: String) { File(from).copyTo(File(to), overwrite = true) }
}

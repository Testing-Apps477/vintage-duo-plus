package com.khumam.gbaduo.n64

import com.khumam.gbaduo.library.RomHeader

/** The codes in the running game: see app/src/main/cpp/n64/widescreen.h. Emu thread only. */
object WidescreenNative {
    /** An address and a value for each line; false when the core can't take them. */
    external fun set(lines: IntArray): Boolean
    /** Before every frame: the codes are in the game while [on]. */
    external fun service(on: Boolean)
}

/** The games there is a widescreen code for (widescreen.txt). They draw more of the world, not a stretched picture of it. */
object Widescreen {
    private val codes: Map<String, IntArray> by lazy {
        val text = Widescreen::class.java.getResourceAsStream("/widescreen.txt")!!.use { it.readBytes().decodeToString() }
        text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
            line.take(16) to line.substringAfterLast(": ").split(", ").flatMap { it.split(' ') }.map { it.toLong(16).toInt() }.toIntArray()
        }
    }

    /** The code for the game whose file starts with [header], or null. */
    fun codeFor(header: ByteArray): IntArray? = identity(header)?.let(codes::get)

    /** The header's two checksums, whichever way round the file has its bytes. */
    private fun identity(header: ByteArray): String? =
        RomHeader.n64BigEndian(header).takeIf { it.size >= 0x18 }?.let { big -> (0x10 until 0x18).joinToString("") { "%02X".format(big[it]) } }
}

package com.khumam.gbaduo.n64

import com.khumam.gbaduo.library.RomHeader
import java.io.File

/** The codes in the running game: see app/src/main/cpp/n64/widescreen.h. Emu thread only. */
object WidescreenNative {
    /** An address and a value for each line; false when the core can't take them. */
    external fun set(lines: IntArray): Boolean
    /** Before every frame: the codes are in the game while [on]. */
    external fun service(on: Boolean)
    /** What the game draws flat over the 3D view (hearts, text, menus) comes out [narrow], to look right in a 16:9 picture. */
    external fun flat(narrow: Boolean)
}

/** The games there is a widescreen code for (widescreen.txt). They draw more of the world, not a stretched picture of it. */
object Widescreen {
    private val codes: Map<String, IntArray> by lazy {
        val text = Widescreen::class.java.getResourceAsStream("/widescreen.txt")!!.use { it.readBytes().decodeToString() }
        text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
            line.take(16) to line.substringAfterLast(": ").split(", ").flatMap { it.split(' ') }.map { it.toLong(16).toInt() }.toIntArray()
        }
    }

    /** The code for the game in [rom], whose file starts with [header], or null. */
    fun codeFor(rom: File, header: ByteArray): IntArray? = identity(header)?.let { codes[it] ?: patchedMario(rom) }

    /**
     * Super Mario 64 (USA) with a patch, which changes the checksums: the code for it, if what that changes is still where it was
     * in the game. The start of the game goes from 0x1000 in the file to 0x80246000 in the memory, as it is.
     */
    private fun patchedMario(rom: File): IntArray? {
        val start = RomHeader.n64BigEndian(rom.inputStream().use { it.readNBytes(MARIO_END) })
        if (start.size < MARIO_END) return null
        fun word(address: Int) = (0..3).fold(0) { value, i -> value shl 8 or (start[address - 0x246000 + 0x1000 + i].toInt() and 0xFF) }
        return codes[MARIO].takeIf { MARIO_WORDS.all { (address, value) -> word(address) == value } }
    }

    private const val MARIO = "635A2BFF8B022326"
    private const val MARIO_END = 0xE7000
    private val MARIO_WORDS = listOf(
        0x325030 to 0x44066000, 0x325034 to 0x44077000, 0x325038 to 0x27A40028, // the view's shape, on its way to guPerspective
        0x27D698 to 0x4606403C, 0x27D6A0 to 0x45000003, 0x27D6CC to 0x4608503C, 0x27D6D4 to 0x45000003, // what is out of sight
    )

    /** The header's two checksums, whichever way round the file has its bytes. */
    private fun identity(header: ByteArray): String? =
        RomHeader.n64BigEndian(header).takeIf { it.size >= 0x18 }?.let { big -> (0x10 until 0x18).joinToString("") { "%02X".format(big[it]) } }
}

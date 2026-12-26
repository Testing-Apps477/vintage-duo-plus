package com.khumam.gbaduo.library

enum class Platform(val id: String, val label: String) {
    GBA("gba", "GBA"),
    GB("gb", "GB"),
    GBC("gbc", "GBC"),
    SNES("snes", "SNES"),
    NES("nes", "NES"),
    NDS("nds", "DS"),
    PSX("psx", "PS1"),
    N64("n64", "N64"),
    PSP("psp", "PSP"),
    ;

    /** The system whose core runs this platform's games. */
    val console: com.khumam.gbaduo.emu.Console get() = when (this) {
        GBA, GB, GBC -> com.khumam.gbaduo.emu.Console.GBA
        SNES -> com.khumam.gbaduo.emu.Console.SNES
        NES -> com.khumam.gbaduo.emu.Console.NES
        NDS -> com.khumam.gbaduo.emu.Console.NDS
        PSX -> com.khumam.gbaduo.emu.Console.PSX
        N64 -> com.khumam.gbaduo.emu.Console.N64
        PSP -> com.khumam.gbaduo.emu.Console.PSP
    }

    companion object {
        fun byId(id: String?): Platform? = entries.firstOrNull { it.id == id }
    }
}

/**
 * What the library needs from a ROM's cartridge header. Pure, no Android deps.
 * The header decides the platform; the file extension is only a fallback for
 * headers too short or damaged to recognise.
 */
data class RomHeader(val platform: Platform, val title: String, val gameCode: String) {

    companion object {
        /** Enough bytes to cover the GBA header (0x00–0xBF), the GB header (0x100–0x14F) and the DS's title and code (0x00–0x0F). */
        const val SIZE = 0x150

        private val EXTENSIONS = setOf("gba", "gb", "gbc")
        /** SNES ROMs: headerless (.sfc) or with a copier header (.smc, .swc, .fig). */
        private val SNES_EXTENSIONS = setOf("sfc", "smc", "swc", "fig")
        /** NES ROMs: iNES / NES 2.0 (.nes) and UNIF (.unf, .unif) files. */
        private val NES_EXTENSIONS = setOf("nes", "unf", "unif")
        /** DS ROMs. */
        private val NDS_EXTENSIONS = setOf("nds")
        /** N64 ROMs in any byte order: big-endian (.z64), byte-swapped (.v64), little-endian words (.n64). */
        private val N64_EXTENSIONS = setOf("z64", "v64", "n64")
        private val ALL_EXTENSIONS = EXTENSIONS + SNES_EXTENSIONS + NES_EXTENSIONS + NDS_EXTENSIONS + N64_EXTENSIONS

        /** First 4 bytes of the Nintendo logo every GB/GBC cartridge carries at 0x104. */
        private val GB_LOGO_START = byteArrayOf(0xCE.toByte(), 0xED.toByte(), 0x66, 0x66)
        private const val GBA_FIXED_OFFSET = 0xB2
        private const val GBA_FIXED_VALUE = 0x96.toByte()

        fun isRomFileName(name: String): Boolean = extensionOf(name) in ALL_EXTENSIONS

        /** The platform a ROM's file name points to, before its header is read; null for an archive or anything else. */
        fun platformForName(name: String): Platform? = when (extensionOf(name)) {
            "gba" -> Platform.GBA
            "gb" -> Platform.GB
            "gbc" -> Platform.GBC
            in SNES_EXTENSIONS -> Platform.SNES
            in NES_EXTENSIONS -> Platform.NES
            in NDS_EXTENSIONS -> Platform.NDS
            in N64_EXTENSIONS -> Platform.N64
            "cso" -> Platform.PSP
            // .iso, .chd and .pbp may be PSP games too: only their contents tell (PspDisc).
            in com.khumam.gbaduo.disc.DiscFiles.DISC_EXTENSIONS -> Platform.PSX
            else -> null
        }

        fun parse(fileName: String, header: ByteArray): RomHeader {
            // SNES and NES headers hold no usable title (a SNES header also sits past what the library reads):
            // the file name gives it, and packs match these games by checksum.
            when (extensionOf(fileName)) {
                in SNES_EXTENSIONS -> return RomHeader(Platform.SNES, fileName.substringBeforeLast('.').ifBlank { fileName }, "")
                in NES_EXTENSIONS -> return RomHeader(Platform.NES, fileName.substringBeforeLast('.').ifBlank { fileName }, "")
                // A DS cartridge: the title at 0x00 (12 characters) and the four-letter game code at 0x0C ("A2DE").
                in NDS_EXTENSIONS -> {
                    val title = ascii(header, 0x00, 12)
                    return RomHeader(Platform.NDS, title.ifBlank { fileName.substringBeforeLast('.') }, ascii(header, 0x0C, 4))
                }
                // An N64 cartridge: the internal name at 0x20 (20 characters) and the game id at 0x3B ("CZLE"), in
                // the file's own byte order, put back in the N64's first.
                in N64_EXTENSIONS -> {
                    val big = n64BigEndian(header)
                    val title = ascii(big, 0x20, 20)
                    return RomHeader(Platform.N64, title.ifBlank { fileName.substringBeforeLast('.') }, ascii(big, 0x3B, 4))
                }
                "cso" -> return RomHeader(Platform.PSP, com.khumam.gbaduo.disc.DiscFiles.stem(fileName).ifBlank { fileName }, "")
                // A PS1 disc has no cartridge header: the file name gives the title (the serial comes from the disc).
                in com.khumam.gbaduo.disc.DiscFiles.DISC_EXTENSIONS ->
                    return RomHeader(Platform.PSX, com.khumam.gbaduo.disc.DiscFiles.title(fileName).ifBlank { fileName }, "")
            }
            val platform = detectPlatform(fileName, header)
            return if (platform == Platform.GBA) parseGba(fileName, header) else parseGb(fileName, header, platform)
        }

        /** [header] in the N64's big-endian byte order, from a .z64, .v64 (byte-swapped) or .n64 (little-endian words). */
        fun n64BigEndian(header: ByteArray): ByteArray {
            if (header.size < 4) return header
            val magic = ((header[0].toInt() and 0xFF) shl 24) or ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
            val flip = when (magic) {
                0x37804012 -> 1
                0x40123780 -> 3
                else -> 0
            }
            if (flip == 0) return header
            val length = header.size and (if (flip == 1) 1 else 3).inv()
            return ByteArray(length) { header[it xor flip] }
        }

        private fun extensionOf(name: String): String = name.substringAfterLast('.', "").lowercase()

        private fun detectPlatform(fileName: String, header: ByteArray): Platform {
            if (header.size >= SIZE && GB_LOGO_START.indices.all { header[0x104 + it] == GB_LOGO_START[it] }) {
                return if (isCgb(header[0x143])) Platform.GBC else Platform.GB
            }
            if (header.size > GBA_FIXED_OFFSET && header[GBA_FIXED_OFFSET] == GBA_FIXED_VALUE) {
                return Platform.GBA
            }
            return when (extensionOf(fileName)) {
                "gbc" -> Platform.GBC
                "gb" -> Platform.GB
                else -> Platform.GBA
            }
        }

        private fun isCgb(flag: Byte): Boolean {
            val value = flag.toInt() and 0xFF
            return value == 0x80 || value == 0xC0
        }

        private fun parseGba(fileName: String, header: ByteArray): RomHeader {
            val title = ascii(header, 0xA0, 12)
            val code = ascii(header, 0xAC, 4)
            return RomHeader(Platform.GBA, title.ifBlank { fileName }, code)
        }

        /** Mirrors mGBA's GBGetGameCode so library codes match `NativeCore.gameCode()` (and pack manifests). */
        private fun parseGb(fileName: String, header: ByteArray, platform: Platform): RomHeader {
            if (header.size < SIZE) return RomHeader(platform, fileName, "")
            val cgbFlag = header[0x143].toInt() and 0xFF
            val newLicensee = (header[0x14B].toInt() and 0xFF) == 0x33
            val titleEnd = when {
                newLicensee -> 0x13F // 0x13F–0x142 is the manufacturer code
                cgbFlag and 0x80 != 0 -> 0x143
                else -> 0x144
            }
            val title = ascii(header, 0x134, titleEnd - 0x134)
            val prefix = if (cgbFlag == 0xC0) "CGB-" else "DMG-"
            val maker = if (newLicensee) ascii(header, 0x13F, 4).padEnd(4, '?') else "????"
            return RomHeader(platform, title.ifBlank { fileName }, prefix + maker)
        }

        /** Printable ASCII up to the first NUL, trimmed. */
        private fun ascii(header: ByteArray, offset: Int, length: Int): String {
            if (offset >= header.size) return ""
            val end = minOf(offset + length, header.size)
            val chars = StringBuilder()
            for (i in offset until end) {
                val c = header[i].toInt() and 0xFF
                if (c == 0) break
                if (c in 0x20..0x7E) chars.append(c.toChar())
            }
            return chars.toString().trim()
        }
    }
}

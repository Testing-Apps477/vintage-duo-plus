package com.khumam.gbaduo.companion

import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32

/**
 * A game's second checksum for pack matching. The library and saves key a game by its whole file's CRC32, but an
 * NES pack names its ROM by the No-Intro CRC32 (without the 16-byte iNES header, which differs between dumps of
 * the same cartridge), the one the core reports in game. The library records the pair here when it reads an NES
 * ROM, so "Get from web", the pack list and the shelf find NES packs too.
 */
object CrcAliases {
    private val aliases = ConcurrentHashMap<Long, Long>()

    fun put(fileCrc: Long, coreCrc: Long) {
        if (fileCrc != coreCrc) aliases[fileCrc] = coreCrc
    }

    fun has(fileCrc: Long): Boolean = aliases.containsKey(fileCrc)

    /** True when [crc32] or its alias is one of [listed]. */
    fun matches(listed: List<Long>, crc32: Long): Boolean = crc32 in listed || aliases[crc32]?.let { it in listed } == true

    /** The CRC32 of an iNES file without its header (and trainer), as No-Intro and the NES core list it; null if [rom] isn't one. */
    fun nesCoreCrc32(rom: ByteArray): Long? {
        if (rom.size <= 16 || rom[0] != 'N'.code.toByte() || rom[1] != 'E'.code.toByte() ||
            rom[2] != 'S'.code.toByte() || rom[3] != 0x1A.toByte()) return null
        var skip = 16
        if (rom[6].toInt() and 0x04 != 0 && rom.size > 16 + 512) skip += 512
        return CRC32().apply { update(rom, skip, rom.size - skip) }.value
    }
}

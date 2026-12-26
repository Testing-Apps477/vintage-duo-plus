package com.khumam.gbaduo.psp

import com.khumam.gbaduo.disc.DiscFiles
import com.khumam.gbaduo.library.Platform
import com.khumam.gbaduo.library.RomHeader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class PspDiscTest {
    private class Bytes(val data: ByteArray) : PspDisc.Source {
        override fun read(position: Long, out: ByteArray, offset: Int, length: Int): Int {
            if (position >= data.size) return 0
            // Never more than 1000 bytes at once: callers have to cope with short reads.
            val n = minOf(length, data.size - position.toInt(), 1000)
            data.copyInto(out, offset, position.toInt(), position.toInt() + n)
            return n
        }
    }

    private fun ByteArray.put(at: Int, value: Int, bytes: Int = 4) { for (i in 0 until bytes) this[at + i] = (value ushr (8 * i)).toByte() }
    private fun ByteArray.put(at: Int, text: String) = text.toByteArray().copyInto(this, at)

    private fun sfo(vararg values: Pair<String, String>): ByteArray {
        val keys = ByteArrayOutputStream()
        val data = ByteArrayOutputStream()
        val index = ByteArray(values.size * 16)
        values.forEachIndexed { i, (key, value) ->
            val bytes = value.toByteArray() + 0
            index.put(i * 16, keys.size(), 2)
            index.put(i * 16 + 2, 0x0204, 2)
            index.put(i * 16 + 4, bytes.size)
            index.put(i * 16 + 8, bytes.size + 4)
            index.put(i * 16 + 12, data.size())
            keys.write(key.toByteArray() + 0)
            data.write(bytes + ByteArray(4))
        }
        val head = ByteArray(20)
        head.put(0, "\u0000PSF")
        head.put(4, 0x101)
        head.put(8, 20 + index.size)
        head.put(12, 20 + index.size + keys.size())
        head.put(16, values.size)
        return head + index + keys.toByteArray() + data.toByteArray()
    }

    private fun entry(name: String, sector: Int, size: Int): ByteArray {
        val length = (33 + name.length + 1) and 1.inv()
        return ByteArray(length).apply {
            this[0] = length.toByte()
            put(2, sector); put(10, size)
            this[32] = name.length.toByte()
            put(33, name)
        }
    }

    /** A disc image with PSP_GAME/PARAM.SFO, behind enough other files that the folder takes two sectors. */
    private fun iso(system: String, sfo: ByteArray?): ByteArray {
        val image = ByteArray(24 * 2048)
        val volume = 16 * 2048
        image[volume] = 1
        image.put(volume + 1, "CD001")
        image.put(volume + 8, system.padEnd(32))
        image.put(volume + 156 + 2, 18)
        image.put(volume + 156 + 10, 4096)
        var at = 18 * 2048
        for (i in 0 until 40) entry("FILE%02d.BIN;1".format(i), 23, 1).let { if (at + it.size <= 19 * 2048) { it.copyInto(image, at); at += it.size } }
        if (sfo != null) {
            entry("PSP_GAME", 20, 2048).copyInto(image, 19 * 2048)
            entry("PARAM.SFO", 21, sfo.size).copyInto(image, 20 * 2048)
            sfo.copyInto(image, 21 * 2048)
        }
        return image
    }

    private fun cso(image: ByteArray, plainBlock: Int): ByteArray {
        val blocks = image.size / 2048
        val header = ByteArray(24 + (blocks + 1) * 4)
        header.put(0, "CISO"); header.put(4, 24); header.put(8, image.size); header.put(16, 2048); header[20] = 1
        val body = ByteArrayOutputStream()
        for (i in 0 until blocks) {
            val block = image.copyOfRange(i * 2048, (i + 1) * 2048)
            val at = header.size + body.size()
            if (i == plainBlock) {
                header.put(24 + i * 4, at or (1 shl 31))
                body.write(block)
            } else {
                header.put(24 + i * 4, at)
                val deflater = Deflater(9, true).apply { setInput(block); finish() }
                val out = ByteArray(4096)
                body.write(out, 0, deflater.deflate(out))
                deflater.end()
            }
        }
        header.put(24 + blocks * 4, header.size + body.size())
        return header + body.toByteArray()
    }

    private fun pbp(sfo: ByteArray, data: String): ByteArray {
        val header = ByteArray(0x28)
        header.put(0, "\u0000PBP")
        for (i in 0 until 8) header.put(8 + i * 4, if (i == 0) 0x28 else 0x28 + sfo.size)
        return header + sfo + data.toByteArray() + ByteArray(16)
    }

    private val game = sfo("CATEGORY" to "UG", "DISC_ID" to "ULUS10041", "TITLE" to "Some\nGame")

    @Test fun aPspDiscGivesItsIdAndTitle() {
        assertEquals(PspDisc.Info("ULUS-10041", "Some Game"), PspDisc.identify(Bytes(iso("PSP GAME", game))))
    }

    @Test fun aPs1DiscIsNotAPspGame() {
        assertNull(PspDisc.identify(Bytes(iso("PLAYSTATION", null))))
        assertNull(PspDisc.identify(Bytes(ByteArray(100))))
        assertNull(PspDisc.identify(Bytes(ByteArray(40 * 2048))))
    }

    @Test fun aCompressedDiscReadsLikeThePlainOne() {
        // The folder's second sector stored as it is, everything else deflated.
        assertEquals(PspDisc.Info("ULUS-10041", "Some Game"), PspDisc.identify(Bytes(cso(iso("PSP GAME", game), plainBlock = 19))))
    }

    @Test fun aDamagedCsoIsStillAPspGame() {
        val broken = cso(iso("PSP GAME", game), 3).copyOf(200)
        assertEquals(PspDisc.Info("", ""), PspDisc.identify(Bytes(broken)))
    }

    @Test fun anEbootIsAPspGameUnlessItHoldsAPs1One() {
        val sold = sfo("CATEGORY" to "EG", "DISC_ID" to "NPUH10001", "TITLE" to "Sold")
        assertEquals(PspDisc.Info("NPUH-10001", "Sold"), PspDisc.identify(Bytes(pbp(sold, "NPUMDIMG"))))
        val ps1 = sfo("CATEGORY" to "ME", "DISC_ID" to "SLUS00594", "TITLE" to "Old")
        assertNull(PspDisc.identify(Bytes(pbp(ps1, "PSISOIMG0000"))))
        assertNull(PspDisc.identify(Bytes(pbp(sfo("TITLE" to "Old"), "PSTITLEIMG000000"))))
    }

    @Test fun homebrewHasNoIdOfItsOwn() {
        val homebrew = sfo("CATEGORY" to "MG", "DISC_ID" to "UCJS10041", "TITLE" to "Cube")
        assertEquals(PspDisc.Info("", "Cube"), PspDisc.identify(Bytes(pbp(homebrew, ""))))
        assertNotEquals(PspDisc.identityCrc32("", "Cube.pbp"), PspDisc.identityCrc32("", "Other.pbp"))
        assertEquals(PspDisc.identityCrc32("ULUS-10041", "a.iso"), PspDisc.identityCrc32("ULUS-10041", "b.cso"))
    }

    @Test fun fileNames() {
        assertTrue(DiscFiles.isDisc("Game (USA).cso"))
        assertEquals(Platform.PSP, RomHeader.platformForName("Game (USA).cso"))
        assertEquals(Platform.PSX, RomHeader.platformForName("Game (USA).iso"))
        assertTrue(PspDisc.maybePsp("Game.ISO"))
        assertFalse(PspDisc.maybePsp("Game.cue"))
    }

    @Test fun languages() {
        assertEquals("Spanish", PspSettings.languageFor("es"))
        assertEquals("Chinese Traditional", PspSettings.languageFor("zh", country = "TW"))
        assertEquals("Chinese Simplified", PspSettings.languageFor("zh", script = "Hans", country = "TW"))
        assertEquals("English", PspSettings.languageFor("pl"))
    }

    @Test fun shortFilesDoNotThrow() {
        val image = iso("PSP GAME", game)
        for (size in listOf(3, 16 * 2048 + 10, 18 * 2048, 21 * 2048 + 8)) PspDisc.identify(Bytes(image.copyOf(size)))
        for (cut in 0 until game.size) PspDisc.sfo(game.copyOf(cut))
        assertArrayEquals(arrayOf("Some\nGame"), arrayOf(PspDisc.sfo(game)["TITLE"]))
    }
}

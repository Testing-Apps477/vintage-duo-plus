package com.khumam.gbaduo.disc

import com.khumam.gbaduo.library.TexturePackFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PsxTexturesTest {

    @Test
    fun `a serial is read however it is written`() {
        for (text in listOf("SCUS-94163", "scus 94163", "SCUS_941.63", " SCUS94163 ")) assertEquals("SCUS-94163", PsxTextures.serial(text))
        for (text in listOf("", "Final Fantasy", "SCUS-9416", "../SCUS-94163")) assertNull(PsxTextures.serial(text))
    }

    @Test
    fun `a pack serves every disc of its game and no other game`() {
        val packs = listOf("SCUS-94163", "SLUS-00892")
        assertEquals("SCUS-94163", PsxTextures.closest("SCUS-94163", packs))
        assertEquals("SCUS-94163", PsxTextures.closest("SCUS-94165", packs))
        assertEquals("SLUS-00892", PsxTextures.closest("SLUS-00894", packs))
        assertNull(PsxTextures.closest("SCUS-94166", packs))
        assertNull(PsxTextures.closest("SLES-00892", packs))
        assertNull(PsxTextures.closest("", packs))
        assertEquals("SCUS-94164", PsxTextures.closest("SCUS-94164", listOf("SCUS-94163", "SCUS-94164")))
    }

    @Test
    fun `only pictures and DuckStation's config go in, never outside the pack`() {
        assertTrue(PsxTextures.wanted("SCUS-94163/replacements/texupload-P8-1.png"))
        assertTrue(PsxTextures.wanted("config.yaml"))
        assertFalse(PsxTextures.wanted("readme.txt"))
        assertFalse(PsxTextures.wanted("__MACOSX/a/._x.png"))

        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { out ->
            for (name in listOf("a/", "a/one.png", "../two.png", "b\\three.PNG", "notes.txt")) {
                out.putNextEntry(ZipEntry(name)); if (!name.endsWith("/")) out.write(ByteArray(10)); out.closeEntry()
            }
        }
        val dir = Files.createTempDirectory("pack").toFile()
        val pack = File(dir, "pack")
        val count = TexturePackFiles.importZip(ByteArrayInputStream(zip.toByteArray()),
            { path -> if (PsxTextures.wanted(path)) File(pack, path) else null }, {})
        assertEquals(2, count)
        assertEquals(listOf("pack/a/one.png", "pack/b/three.PNG"),
            dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path }.sorted().toList())
        dir.deleteRecursively()
    }
}

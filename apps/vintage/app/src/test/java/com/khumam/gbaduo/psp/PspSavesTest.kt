package com.khumam.gbaduo.psp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PspSavesTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var dir: File
    private val saves get() = PspSaves(dir)
    private val saveFile get() = File(dir, "game.sav")

    @Before fun setUp() { dir = temp.newFolder("game") }

    private fun save(folder: String, file: String, text: String, into: File = dir) =
        File(into, "memstick/PSP/SAVEDATA/$folder/$file").apply { parentFile!!.mkdirs(); writeText(text) }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()) } }
    }.toByteArray()

    @Test fun aGameWithNoSavesHasNoSaveFile() {
        assertTrue(saves.unpack())
        assertFalse(saves.pack())
        assertFalse(saveFile.exists())
        assertTrue(File(dir, "memstick").isDirectory)
    }

    @Test fun savesTravelToAnotherDevice() {
        saves.unpack()
        save("ULUS10041DATA00", "DATA.BIN", "level 3")
        assertTrue(saves.pack())
        assertFalse("nothing new", saves.pack())
        val other = temp.newFolder("other")
        saveFile.copyTo(File(other, "game.sav"))
        assertTrue(PspSaves(other).unpack())
        assertEquals("level 3", File(other, "memstick/PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN").readText())
        assertFalse(PspSaves(other).pack())
    }

    @Test fun aSaveIsPackedOnceItHasSettled() {
        saves.unpack()
        val running = saves
        assertFalse(running.packWhenSettled())
        save("ULUS10041DATA00", "DATA.BIN", "half")
        assertFalse(running.packWhenSettled())
        save("ULUS10041DATA00", "PARAM.SFO", "rest")
        assertFalse("still being written", running.packWhenSettled())
        assertTrue(running.packWhenSettled())
        assertFalse(running.packWhenSettled())
    }

    @Test fun aNewerSaveFileReplacesTheMemoryStickAndTheOldSavesAreKept() {
        saves.unpack()
        save("ULUS10041DATA00", "DATA.BIN", "old")
        saves.pack()
        saveFile.writeBytes(zip("ULUS10041DATA01/DATA.BIN" to "new"))
        assertFalse("a save file from elsewhere isn't written over", saves.pack())
        assertTrue(saves.unpack())
        assertEquals("new", File(dir, "memstick/PSP/SAVEDATA/ULUS10041DATA01/DATA.BIN").readText())
        assertFalse(File(dir, "memstick/PSP/SAVEDATA/ULUS10041DATA00").exists())
        assertEquals("old", File(dir, "memstick/SAVEDATA.old/ULUS10041DATA00/DATA.BIN").readText())
    }

    @Test fun progressMadeSinceTheLastSaveFileWaitsForThePackBeforeUnpack() {
        saves.unpack()
        save("ULUS10041DATA00", "DATA.BIN", "one")
        saves.pack()
        // The app was killed before this one was packed.
        save("ULUS10041DATA00", "DATA.BIN", "later")
        assertTrue(saves.pack())
        assertTrue(saves.unpack())
        assertEquals("later", File(dir, "memstick/PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN").readText())
    }

    @Test fun aFileThatIsNotAZipIsLeftAlone() {
        saves.unpack()
        save("ULUS10041DATA00", "DATA.BIN", "mine")
        saveFile.writeText("not a zip")
        assertFalse(saves.pack())
        assertFalse(saves.unpack())
        assertEquals("mine", File(dir, "memstick/PSP/SAVEDATA/ULUS10041DATA00/DATA.BIN").readText())
        assertEquals("not a zip", saveFile.readText())
    }

    @Test fun zipsMadeByHand() {
        assertEquals("ULUS1/A.BIN", PspSaves.savePath("PSP/SAVEDATA/ULUS1/A.BIN"))
        assertEquals("ULUS1/A.BIN", PspSaves.savePath("savedata\\ULUS1\\A.BIN"))
        assertEquals("ULUS1/A.BIN", PspSaves.savePath("ULUS1/A.BIN"))
        for (bad in listOf("A.BIN", "../A.BIN", "ULUS1/..", "PSP/SAVEDATA/ULUS1/../../A.BIN", "__MACOSX/A.BIN")) assertNull(bad, PspSaves.savePath(bad))
        assertTrue(PspSaves.isSaveZip(zip("SAVEDATA/ULUS1/A.BIN" to "x")))
        assertFalse(PspSaves.isSaveZip(zip("readme.txt" to "x")))
        assertFalse(PspSaves.isSaveZip("junk".toByteArray()))
    }
}

package com.khumam.gbaduo.disc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscFilesTest {
    @Test fun discTagsWithAndWithoutBrackets() {
        assertEquals(2, DiscFiles.discNumber("Final Fantasy VII (USA) (Disc 2).cue"))
        assertEquals(2, DiscFiles.discNumber("Final Fantasy VII - CD2.bin"))
        assertEquals(3, DiscFiles.discNumber("FF7_Disc3.cue"))
        assertEquals(1, DiscFiles.discNumber("Final Fantasy VII Disc 1.chd"))
        assertNull(DiscFiles.discNumber("Discworld 2.cue"))
        assertNull(DiscFiles.discNumber("Abcd1.cue"))
        assertEquals("Final Fantasy VII", DiscFiles.title("Final Fantasy VII - CD2.bin"))
    }

    @Test fun setInOneFolderIsOneGame() {
        val listed = DiscFiles.select(listOf("FF7 - Disc 2.chd", "FF7 - Disc 1.chd", "FF7 - Disc 3.chd")) { null }
        assertEquals(1, listed.size)
        assertEquals(listOf("FF7 - Disc 1.chd", "FF7 - Disc 2.chd", "FF7 - Disc 3.chd"), listed[0].discs)
        assertEquals("FF7", listed[0].title)
    }

    @Test fun setSplitOverFoldersIsOneGame() {
        val games = (3 downTo 1).map { n ->
            val cue = "Final Fantasy VII (USA) (Disc $n).cue"
            val bin = "Final Fantasy VII (USA) (Disc $n).bin"
            DiscFiles.InFolder("ps1", "Final Fantasy VII (USA) (Disc $n)",
                DiscFiles.select(listOf(cue, bin)) { if (it == cue) "FILE \"$bin\" BINARY\n" else null }.single())
        } + DiscFiles.InFolder("ps1", "Crash Bandicoot (USA)",
            DiscFiles.Listed("Crash Bandicoot (USA).cue", listOf("Crash Bandicoot (USA).cue"), "Crash Bandicoot (USA)"))
        val (hidden, titles) = DiscFiles.splitSets(games)
        assertEquals(setOf(0, 1), hidden)
        assertEquals(mapOf(2 to "Final Fantasy VII (USA)"), titles)
    }

    @Test fun foldersUnderDifferentParentsStayApart() {
        val games = listOf(
            DiscFiles.InFolder("a", "X (Disc 1)", DiscFiles.Listed("X (Disc 1).chd", listOf("X (Disc 1).chd"), "X")),
            DiscFiles.InFolder("b", "X (Disc 2)", DiscFiles.Listed("X (Disc 2).chd", listOf("X (Disc 2).chd"), "X")),
        )
        assertTrue(DiscFiles.splitSets(games).first.isEmpty())
    }
}

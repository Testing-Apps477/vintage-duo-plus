package com.khumam.gbaduo.cheats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CheatListTest {

    private fun entries(vararg names: String) = names.map { ChtFile.Entry(it, "code-$it", false) }

    private fun CheatList.names() = cheats.map { it.description }

    private fun CheatList.id(name: String) = cheats.first { it.description == name }.id

    private fun list(vararg names: String) = CheatList.EMPTY.addAll(entries(*names)).first

    @Test
    fun addKeepsFileOrderAndSkipsDuplicates() {
        val (first, added) = CheatList.EMPTY.addAll(entries("a", "b"))
        assertEquals(2, added)
        val (second, addedAgain) = first.addAll(listOf(ChtFile.Entry("b", "CODE- B", true), ChtFile.Entry("c", "code-c", true)))
        assertEquals(1, addedAgain) // "b" has the same name and code once case and spacing are set aside
        assertEquals(listOf("a", "b", "c"), second.names())
        assertEquals(listOf("c"), second.active().map { it.description })
    }

    @Test
    fun favouritesGoFirstAndUnstarringReturnsToTheTopOfTheRest() {
        var cheats = list("a", "b", "c", "d")
        cheats = cheats.toggleFavorite(cheats.id("c"))
        assertEquals(listOf("c", "a", "b", "d"), cheats.names())
        cheats = cheats.toggleFavorite(cheats.id("d"))
        assertEquals(listOf("c", "d", "a", "b"), cheats.names())
        cheats = cheats.toggleFavorite(cheats.id("c"))
        assertEquals(listOf("d", "c", "a", "b"), cheats.names())
        assertFalse(cheats.cheats[1].favorite)
    }

    @Test
    fun movingStaysInsideItsGroup() {
        var cheats = list("a", "b", "c")
        cheats = cheats.toggleFavorite(cheats.id("a"))
        assertSame(cheats, cheats.move(cheats.id("b"), -1)) // would pass the favourite
        assertSame(cheats, cheats.move(cheats.id("a"), +1))
        assertSame(cheats, cheats.move(cheats.id("c"), +1)) // already last
        cheats = cheats.move(cheats.id("c"), -1)
        assertEquals(listOf("a", "c", "b"), cheats.names())
    }

    @Test
    fun theCoreGetsCheatsInFileOrderWhateverTheListOrder() {
        var cheats = list("master", "x", "y")
        cheats.cheats.forEach { cheats = cheats.toggle(it.id) }
        cheats = cheats.toggleFavorite(cheats.id("y")).move(cheats.id("x"), -1)
        assertEquals(listOf("master", "x", "y"), cheats.active().map { it.description })
        assertTrue(cheats.names().first() == "y")
    }

    @Test
    fun removeAllOffAndClear() {
        var cheats = list("a", "b")
        cheats = cheats.toggle(cheats.id("a")).toggle(cheats.id("b"))
        assertEquals(listOf("b"), cheats.remove(cheats.id("a")).names())
        assertTrue(cheats.allOff().active().isEmpty())
        assertEquals(2, cheats.allOff().cheats.size)
        val cleared = cheats.clear()
        assertTrue(cleared.isEmpty)
        // Ids are never reused, even after clearing.
        val again = cleared.addAll(entries("z")).first
        assertTrue(again.cheats.single().id > cheats.cheats.maxOf { it.id })
    }

    @Test
    fun savesAndLoads() {
        val dir = Files.createTempDirectory("cheats").toFile()
        try {
            val store = CheatStore.forGameDir(dir)
            assertTrue(store.load().isEmpty) // no file yet
            var cheats = list("a", "b", "c")
            cheats = cheats.toggle(cheats.id("b")).toggleFavorite(cheats.id("c"))
            store.save(cheats)
            val loaded = store.load()
            assertEquals(cheats.cheats, loaded.cheats)
            assertEquals(cheats.addAll(entries("d")).first.cheats, loaded.addAll(entries("d")).first.cheats)
            File(dir, "cheats.json").writeText("not json")
            assertTrue(store.load().isEmpty)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionReportsCodesTheCoreRefused() {
        var applied: List<String>? = null
        val session = CheatSession({
            object : CheatBackend {
                override fun apply(codes: Array<String>): BooleanArray {
                    applied = codes.toList()
                    return BooleanArray(codes.size) { it != 1 }
                }
            }
        })
        var cheats = list("a", "b", "c")
        cheats.cheats.forEach { cheats = cheats.toggle(it.id) }
        session.request(cheats.active())
        session.service(hardcore = true)
        assertEquals(null, applied) // hardcore: nothing reaches the core
        session.request(cheats.active())
        session.service(hardcore = false)
        assertEquals(listOf("code-a", "code-b", "code-c"), applied)
        assertEquals(setOf(cheats.id("b")), session.rejected)
        applied = null
        session.service(hardcore = false) // nothing new asked for
        assertEquals(null, applied)
    }

    @Test
    fun replaceDropsTheOldListAndKeepsCountingIds() {
        var cheats = list("a", "b")
        cheats = cheats.toggleFavorite(cheats.id("b"))
        val oldMax = cheats.cheats.maxOf { it.id }
        val (replaced, added) = cheats.replaceAll(entries("c", "d", "c"))
        assertEquals(2, added)
        assertEquals(listOf("c", "d"), replaced.names())
        assertTrue(replaced.cheats.all { it.id > oldMax && !it.favorite })
    }

    @Test
    fun manualCheatIsAddedOnAtTheEndAndNotTwice() {
        val (withOne, id) = list("a").addManual("Max money", "82000000+FFFF")
        assertEquals(listOf("a", "Max money"), withOne.names())
        assertEquals(listOf("Max money"), withOne.active().map { it.description })
        assertEquals(withOne.id("Max money"), id)
        val (same, again) = withOne.addManual("Max money", "82000000 + ffff")
        assertEquals(null, again)
        assertEquals(2, same.cheats.size)
    }

    @Test
    fun editKeepsPlaceStarAndState() {
        var cheats = list("a", "b", "c")
        cheats = cheats.toggleFavorite(cheats.id("b")).toggle(cheats.id("b"))
        val edited = cheats.edit(cheats.id("b"), "B2", "NEW")
        assertEquals(listOf("B2", "a", "c"), edited.names())
        assertTrue(edited.cheats[0].favorite && edited.cheats[0].enabled)
        assertEquals("NEW", edited.cheats[0].code)
    }
}

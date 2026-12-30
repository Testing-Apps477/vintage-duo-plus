package com.khumam.gbaduo.player

import com.khumam.gbaduo.emu.Console
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickMenuItemsTest {
    private fun consolesWith(item: QuickMenuItem) = Console.entries.filter { item in QuickMenuItem.of(it) }.toSet()

    @Test
    fun aConsolesOwnRowsAreOnlyInItsList() {
        assertEquals(setOf(Console.N64), consolesWith(QuickMenuItem.SIXTY_FPS))
        assertEquals(setOf(Console.PSX), consolesWith(QuickMenuItem.SWAP_DISC))
        assertEquals(setOf(Console.NDS, Console.PSX, Console.N64, Console.PSP), consolesWith(QuickMenuItem.PERFORMANCE))
        assertEquals(Console.entries.toSet(), consolesWith(QuickMenuItem.SAVE_STATE))
    }

    @Test
    fun theWindowsVersionsRowsAreNotInThePhonesList() {
        assertTrue(consolesWith(QuickMenuItem.WIDESCREEN).isEmpty())
        assertTrue(consolesWith(QuickMenuItem.WINDOW).isEmpty())
        assertTrue(consolesWith(QuickMenuItem.ACHIEVEMENT_RULES).isEmpty())
    }

    @Test
    fun idsAreUnique() = assertEquals(QuickMenuItem.entries.size, QuickMenuItem.entries.map { it.id }.toSet().size)
}

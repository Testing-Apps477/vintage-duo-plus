package com.khumam.gbaduo.player.singlescreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** DS edition: "Screens together" puts the two DS screens edge to edge, as big as they fit. */
class JoinedScreensTest {
    private val ds = 4f / 3f

    @Test fun filledScreensTouchWhenJoined() {
        for ((w, h) in listOf(1812f to 2176f, 2176f to 1812f, 2400f to 1080f, 1080f to 2400f)) {
            for (swapped in listOf(false, true)) {
                val a = SingleScreenLayout.arrange(w, h, 2.6f, ds, swapped = swapped, fill = true, joined = true)
                val first = if (swapped) a.companion else a.game
                val second = if (swapped) a.game else a.companion
                assertEquals(first.width, second.width, .01f)
                assertEquals(first.width / first.height, ds, .01f)
                val stacked = first.x == second.x
                if (stacked) assertEquals(first.bottom, second.y, .01f) else assertEquals(first.right, second.x, .01f)
                assertTrue(second.right <= w + .01f && second.bottom <= h + .01f)
            }
        }
    }

    @Test fun stackedPanesHaveNoGapWhenJoined() {
        val a = SingleScreenLayout.arrange(1080f, 2400f, 2.6f, ds, joined = true)
        assertEquals(a.game.bottom, a.companion.y, .01f)
    }
}

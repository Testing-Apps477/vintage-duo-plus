package com.khumam.gbaduo.emu

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class RewindTimelineTest {
    /** Keeps the last [keep] points, numbered like the native history. */
    private class FakeBackend(private val keep: Int = 1000) : RewindBackend {
        var newest = 0L
        var oldest = 1L
        var busy = false
        var loaded: Long? = null
        var started: Long? = null
        override fun start(bytes: Long): Boolean { started = bytes; return true }
        override fun push() = false
        override fun pop() = Rewinder.EMPTY
        override fun stop() = Unit
        override fun mark(): Long {
            if (busy) return -1
            newest++
            oldest = maxOf(oldest, newest - keep + 1)
            return newest
        }
        override fun oldestPoint() = oldest
        override fun loadPoint(point: Long): Boolean {
            if (point !in oldest..newest) return false
            loaded = point
            newest = point
            return true
        }
    }

    private var picture = 0

    private fun timeline(backend: FakeBackend, pictureBytes: Long = 1000) =
        RewindTimeline(backend, everyFrames = 30, pictureBytes = pictureBytes, takePicture = { "p${picture++}" }, sizeOf = { 10 })

    @Test fun aPointAndPictureEveryThirtyFrames() {
        val timeline = timeline(FakeBackend())
        repeat(29) { timeline.afterFrame() }
        assertNull(timeline.shots())
        repeat(41) { timeline.afterFrame() }
        val shots = timeline.shots()!!
        assertEquals(listOf(30L, 60L, 70L), shots.map { it.frame })
        assertEquals(listOf(1L, 2L, RewindShot.NOW), shots.map { it.point })
        assertEquals("p2", shots.last().picture)
    }

    @Test fun aPointTakenJustNowIsNotOfferedTwice() {
        val timeline = timeline(FakeBackend())
        repeat(60) { timeline.afterFrame() }
        assertEquals(listOf(30L, 60L), timeline.shots()!!.map { it.frame })
        assertEquals(RewindShot.NOW, timeline.shots()!!.last().point)
    }

    @Test fun lookingChangesNothingAndGoingBackForgetsWhatFollowed() {
        val backend = FakeBackend()
        val timeline = timeline(backend)
        repeat(130) { timeline.afterFrame() }
        val shots = timeline.shots()!!
        assertNull(backend.loaded)
        assertTrue(timeline.goTo(shots.last())) // now: nothing to load
        assertNull(backend.loaded)
        assertTrue(timeline.goTo(shots[1]))
        assertEquals(2L, backend.loaded)
        assertFalse(timeline.goTo(shots[3])) // after it: gone
        repeat(35) { timeline.afterFrame() }
        assertEquals(listOf(30L, 60L, 90L, 95L), timeline.shots()!!.map { it.frame })
    }

    @Test fun aBusyHistoryIsTriedAgainAtTheNextFrame() {
        val backend = FakeBackend().apply { busy = true }
        val timeline = timeline(backend)
        repeat(33) { timeline.afterFrame() }
        backend.busy = false
        repeat(3) { timeline.afterFrame() }
        assertEquals(listOf(34L, 36L), timeline.shots()!!.map { it.frame })
    }

    @Test fun picturesOfDroppedPointsAreNotOffered() {
        val timeline = timeline(FakeBackend(keep = 3))
        repeat(30 * 8 + 5) { timeline.afterFrame() }
        assertEquals(listOf(180L, 210L, 240L, 245L), timeline.shots()!!.map { it.frame })
    }

    @Test fun picturesStayWithinTheirMemory() {
        val timeline = timeline(FakeBackend(), pictureBytes = 40)
        repeat(30 * 8 + 5) { timeline.afterFrame() }
        assertEquals(5, timeline.shots()!!.size) // four, and now
    }

    @Test fun onlyWithTheRewindScreenOnAndNotInHardcore() {
        val on = RewindSettings(enabled = true, bufferMb = 64, granularity = 1)
        fun start(settings: RewindSettings?, hardcore: Boolean = false, backend: FakeBackend = FakeBackend()) =
            RewindTimeline.start(settings, hardcore, Console.SNES, { "" }, { 0 }, backend)
        val backend = FakeBackend()
        assertNotNull(start(on, backend = backend))
        assertEquals(48L * 1024 * 1024, backend.started)
        assertNull(start(on, hardcore = true))
        assertNull(start(on.copy(enabled = false)))
        assertNull(start(on.copy(screen = false)))
        assertNull(start(null))
    }

    @Test fun shrinksToRgb565() {
        fun frame(vararg rgb: Int): ByteBuffer = ByteBuffer.allocateDirect(rgb.size * 4).apply {
            rgb.forEach { put((it shr 16).toByte()); put((it shr 8).toByte()); put(it.toByte()); put(0) }
        }
        assertArrayEquals(shortArrayOf(0xF800.toShort(), 0x07E0, 0x001F, 0xFFFF.toShort()),
            RewindPicture.shrink(frame(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF), 4, 1, 4, 1))
        // Every other column of every other row.
        assertArrayEquals(shortArrayOf(0x001F, 0x07E0),
            RewindPicture.shrink(frame(0xFF, 0, 0xFF00, 0, 0, 0, 0, 0), 4, 2, 2, 1))
    }
}

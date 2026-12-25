package com.khumam.gbaduo.emu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RewinderTest {
    private class FakeBackend(private val starts: Boolean = true) : RewindBackend {
        var started: Long? = null
        var pushes = 0
        var pops = 0
        var stopped = false
        var popResult = Rewinder.STEPPED
        override fun start(bytes: Long): Boolean { started = bytes; return starts }
        override fun push(): Boolean { pushes++; return true }
        override fun pop(): Int { pops++; return popResult }
        override fun stop() { stopped = true }
        var records = 0
        var backs = 0
        val resumes = ArrayList<Boolean>()
        override fun record() { records++ }
        var lastStep = 0
        override fun pictureBack(frames: Int): Int { backs++; lastStep = frames; return Rewinder.STEPPED }
        override fun resume(apply: Boolean) { resumes += apply }
    }

    private val on = RewindSettings(enabled = true, bufferMb = 32, granularity = 3, screen = false)

    @Test fun recordsEveryGranularityFrames() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on, hardcore = false, backend = backend)!!
        assertEquals(32L * 1024 * 1024, backend.started)
        repeat(9) { rewinder.afterFrame() }
        assertEquals(3, backend.pushes)
        rewinder.afterFrame()
        rewinder.afterFrame()
        assertEquals(Rewinder.STEPPED, rewinder.stepBack())
        // Stepping back restarts the count: the next point is a full granularity after the rewind ends.
        rewinder.afterFrame()
        rewinder.afterFrame()
        assertEquals(3, backend.pushes)
        rewinder.afterFrame()
        assertEquals(4, backend.pushes)
        rewinder.stop()
        assertEquals(true, backend.stopped)
    }

    @Test fun offInHardcoreOrWhenTurnedOff() {
        val backend = FakeBackend()
        assertNull(Rewinder.start(on, hardcore = true, backend = backend))
        assertNull(Rewinder.start(on.copy(enabled = false), hardcore = false, backend = backend))
        assertNull(Rewinder.start(on.copy(screen = true), hardcore = false, backend = backend)) // the rewind screen's
        assertNull(Rewinder.start(null, hardcore = false, backend = backend))
        assertNull(backend.started)
        assertNull(Rewinder.start(on, hardcore = false, backend = FakeBackend(starts = false)))
        assertNotNull(Rewinder.start(on, hardcore = false, backend = backend))
    }

    @Test fun firstStepPassesOverThePresent() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on.copy(granularity = 1), hardcore = false, backend = backend)!!
        repeat(5) { rewinder.afterFrame() }
        // The newest point is the frame on screen: the first step goes past it, so the picture never moves forward.
        rewinder.stepBack()
        assertEquals(2, backend.pops)
        rewinder.stepBack()
        assertEquals(3, backend.pops)
        // Played again, then rewound: the same.
        rewinder.afterFrame()
        rewinder.stepBack()
        assertEquals(5, backend.pops)
    }

    @Test fun firstStepAfterAnUnrecordedFrameIsAlreadyThePast() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on, hardcore = false, backend = backend)!! // a point every 3 frames
        repeat(4) { rewinder.afterFrame() }
        rewinder.stepBack()
        assertEquals(1, backend.pops)
    }

    @Test fun onlyThePresentRecorded() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on.copy(granularity = 1), hardcore = false, backend = backend)!!
        rewinder.afterFrame()
        backend.popResult = Rewinder.OLDEST
        assertEquals(Rewinder.OLDEST, rewinder.stepBack())
        assertEquals(1, backend.pops)
    }

    @Test fun heldPointsStayForHoldFrames() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on, hardcore = false, backend = backend, holdFrames = 3)!!
        repeat(4) { rewinder.afterFrame() }
        assertEquals(Rewinder.STEPPED, rewinder.stepBack()) // the first step loads at once
        assertEquals(Rewinder.HOLD, rewinder.stepBack())
        assertEquals(Rewinder.HOLD, rewinder.stepBack())
        assertEquals(Rewinder.STEPPED, rewinder.stepBack())
        assertEquals(2, backend.pops)
        // Played again, then rewound: the first step loads at once again.
        rewinder.afterFrame()
        assertEquals(Rewinder.STEPPED, rewinder.stepBack())
        assertEquals(3, backend.pops)
    }

    @Test fun picturesRewindWithoutLoadingAndResumeOnce() {
        val backend = FakeBackend()
        val rewinder = Rewinder.start(on, hardcore = false, backend = backend, pictures = true, pictureStep = 4)!!
        repeat(6) { rewinder.afterFrame() }
        assertEquals(6, backend.records)
        assertEquals(2, backend.pushes)
        rewinder.resume() // never rewound: nothing to do
        assertEquals(0, backend.resumes.size)
        repeat(4) { assertEquals(Rewinder.STEPPED, rewinder.stepBack()) }
        assertEquals(4, backend.backs)
        assertEquals(4, backend.lastStep)
        assertEquals(0, backend.pops)
        rewinder.resume()
        rewinder.resume()
        assertEquals(listOf(true), backend.resumes)
    }
}

package com.khumam.gbaduo.emu

import com.khumam.gbaduo.emu.SceneBeat.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneBeatTest {

    /** Feeds [frames] frames of [change] (by frame number) and returns what each was taken for. */
    private fun SceneBeat.play(frames: Int, change: (Int) -> Float) = List(frames) { tick(change(it)) }

    private fun menu(frame: Int) = if (frame % 3 == 0) 0f else 0.003f

    @Test
    fun aBattleAt15WithABusyMenuIsAScenePictureEveryFourthFrame() {
        val kinds = SceneBeat().play(200) { if (it % 4 == 0) 0.3f + 0.1f * (it % 3) else menu(it) }
        kinds.drop(12).forEachIndexed { i, kind -> assertEquals("frame ${i + 12}", (i + 12) % 4 == 0, kind == Kind.SCENE) }
    }

    @Test
    fun aGameAt30WithATextBoxIsAScenePictureEverySecondFrame() {
        val kinds = SceneBeat().play(100) { if (it % 2 == 0) 0.2f else menu(it) }
        kinds.drop(6).forEachIndexed { i, kind -> assertEquals("frame ${i + 6}", (i + 6) % 2 == 0, kind == Kind.SCENE) }
    }

    @Test
    fun aGameWithNoOverlayIsTakenAsItIs() {
        for (period in 1..4) {
            val kinds = SceneBeat().play(200) { if (it % period == 0) 0.1f + 0.05f * (it % 7) else 0f }
            kinds.forEachIndexed { i, kind -> assertEquals("every $period, frame $i", if (i % period == 0) Kind.SCENE else Kind.SAME, kind) }
        }
    }

    @Test
    fun aMenuOpeningBetweenTheBeatsDoesNotBreakThem() {
        val beat = SceneBeat()
        beat.play(40) { if (it % 4 == 0) 0.06f else menu(it) }
        val kinds = beat.play(40) { if (it % 4 == 0) 0.06f else if (it in 5..7) 0.12f else menu(it) }
        kinds.forEachIndexed { i, kind -> assertEquals("frame $i", i % 4 == 0, kind == Kind.SCENE) }
    }

    @Test
    fun aLateSceneIsStillTheScene() {
        val beat = SceneBeat()
        beat.play(40) { if (it % 4 == 0) 0.3f else menu(it) }
        // The next one takes 6 frames, then every 4 again.
        val scenes = setOf(2, 6, 10, 14, 18)
        val kinds = beat.play(20) { if (it in scenes) 0.3f else 0.003f }
        kinds.forEachIndexed { i, kind -> assertEquals("frame $i", i in scenes, kind == Kind.SCENE) }
    }

    @Test
    fun aCutBetweenTheBeatsIsAScene() {
        val beat = SceneBeat()
        beat.play(40) { if (it % 4 == 0) 0.3f else menu(it) }
        assertEquals(listOf(Kind.SCENE, Kind.OVERLAY, Kind.SCENE), beat.play(3) { listOf(0.3f, 0.003f, 0.9f)[it] })
    }

    @Test
    fun aSceneThatGoesCalmIsFollowedAgainSoon() {
        val beat = SceneBeat()
        beat.play(40) { if (it % 4 == 0) 0.8f else menu(it) }
        val kinds = beat.play(60) { if (it % 4 == 0) 0.02f else 0.002f }
        kinds.drop(12).forEachIndexed { i, kind -> assertEquals("frame ${i + 12}", (i + 12) % 4 == 0, kind == Kind.SCENE) }
    }

    @Test
    fun aGameThatSpeedsUpIsTakenAsItIsAgain() {
        for (faster in 1..2) {
            val beat = SceneBeat()
            beat.play(40) { if (it % 4 == 0) 0.3f else menu(it) }
            val kinds = beat.play(60) { if (it % faster == 0) 0.3f else 0f }
            assertTrue("every $faster", kinds.drop(20).filterIndexed { i, _ -> i % faster == 0 }.all { it == Kind.SCENE })
        }
    }

    @Test
    fun aStillPictureForgetsTheBeat() {
        val beat = SceneBeat()
        beat.play(40) { if (it % 4 == 0) 0.3f else menu(it) }
        beat.play(70) { 0f }
        assertEquals(List(5) { Kind.SCENE }, beat.play(5) { 0.003f })
    }
}

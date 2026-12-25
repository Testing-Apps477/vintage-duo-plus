package com.khumam.gbaduo.n64

import com.khumam.gbaduo.cheats.Cheat
import com.khumam.gbaduo.cheats.CheatBackend
import com.khumam.gbaduo.cheats.CheatSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SixtyFpsTest {

    private class FakeGame(var setting: Int) : HfrBackend {
        override fun mode() = setting
        override fun setMode(mode: Int): Boolean {
            if (setting == SixtyFps.NONE) return false
            setting = mode
            return true
        }
    }

    private fun cheat(id: Long, name: String) = Cheat(id, name, "code-$id", enabled = true)

    @Test
    fun cheatsAreFoundByName() {
        for (name in listOf("60 FPS", "60fps mode", "Run at 60-fps", "60 frames per second")) assertTrue(name, SixtyFps.isCheat(cheat(1, name)))
        for (name in listOf("30 FPS", "160 fps", "Infinite health", "60 rupees")) assertFalse(name, SixtyFps.isCheat(cheat(1, name)))
    }

    @Test
    fun toggleSwitchesAndRemembers() {
        val game = FakeGame(1) // the patch's own default, up to 30 fps
        val saves = ArrayList<Int>()
        val session = SixtyFpsSession(SixtyFps.SMOOTHED, { saves += it }, game)
        val seen = ArrayList<Int>()
        session.toggle { seen += it }
        session.service(10)
        session.service(11) // one press, one switch
        session.toggle { seen += it }
        session.service(12)
        assertEquals(listOf(SixtyFps.SMOOTHED, SixtyFps.STANDARD), seen)
        assertEquals(seen, saves)
    }

    @Test
    fun lastSettingGoesInOnceTheGameHasReadItsOwn() {
        val game = FakeGame(1)
        var saved = -5
        val session = SixtyFpsSession(SixtyFps.STANDARD, { saved = it }, game)
        session.service(SixtyFpsSession.RESTORE_FRAME - 1)
        assertEquals(1, game.setting)
        session.service(SixtyFpsSession.RESTORE_FRAME)
        assertEquals(SixtyFps.STANDARD, game.setting)
        game.setting = SixtyFps.VARIABLE // changed in the game's own Options: left alone, and kept
        session.service(SixtyFpsSession.RESTORE_FRAME + 1)
        session.stopped()
        assertEquals(SixtyFps.VARIABLE, game.setting)
        assertEquals(SixtyFps.VARIABLE, saved)
    }

    @Test
    fun gameWithoutThePatchIsLeftAlone() {
        var saved = false
        val session = SixtyFpsSession(SixtyFps.SMOOTHED, { saved = true }, FakeGame(SixtyFps.NONE))
        var seen = 5
        session.toggle { seen = it }
        session.service(200)
        session.stopped()
        assertEquals(SixtyFps.NONE, seen)
        assertFalse(saved)
    }

    @Test
    fun ocarinaCheatWaitsForAFastProcessorBefore60() {
        val asked = ArrayList<Int>()
        val session = SixtyFpsSession(SixtyFps.SMOOTHED, {}, object : HfrBackend {
            override fun mode() = SixtyFps.NONE
            override fun setMode(mode: Int) = false
            override fun ocarina(fps: Int): Int { asked += fps; return 20 }
        })
        assertFalse(session.isOcarina)
        session.service(1)
        assertTrue(session.isOcarina)
        session.ocarina = 60
        session.service(2)
        session.fastProcessor = true
        session.service(3)
        session.ocarina = 30
        session.service(4)
        assertEquals(listOf(0, 30, 60, 30), asked)
    }

    @Test
    fun sixtyFpsCheatIsUndoneBeforeTheCoreForgetsIt() {
        val calls = ArrayList<String>()
        val session = CheatSession({
            object : CheatBackend {
                override fun apply(codes: Array<String>): BooleanArray {
                    calls += "apply " + codes.joinToString(",")
                    return BooleanArray(codes.size) { codes[it] != "code-1" }
                }
                override fun undo(index: Int) { calls += "undo $index" }
            }
        }, undone = SixtyFps::isCheat)
        val refused = cheat(1, "Typo")
        val health = cheat(2, "Infinite health")
        val sixty = cheat(3, "60 FPS")
        session.request(listOf(refused, health, sixty))
        session.service(hardcore = false)
        session.request(listOf(refused, health))
        session.service(hardcore = false)
        session.request(listOf(health))
        session.service(hardcore = false)
        // The core numbers the ones it took: the refused one has no place.
        assertEquals(listOf("apply code-1,code-2,code-3", "undo 1", "apply code-1,code-2", "apply code-2"), calls)
    }
}

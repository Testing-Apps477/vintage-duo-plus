package com.khumam.gbaduo.achievements

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AchievementSetsTest {
    private val json = """
        {"game":"Castle Quest","image":"https://media.retroachievements.org/Images/1.png","hardcore":false,
         "sets":[{"id":10,"title":"Castle Quest","badge":"","total":3,"unlocked":1,"points":30,"pointsUnlocked":5},
                 {"id":11,"title":"Bonus","badge":"https://media.retroachievements.org/Images/2.png","total":1,"unlocked":1,"points":10,"pointsUnlocked":10}],
         "achievements":[
           {"set":10,"title":"Gems","description":"8 gems","progress":"4/8","percent":50.0,"badge":"b","points":10,"unlocked":false,"almost":true,"time":0},
           {"set":10,"title":"Boss","description":"No damage","progress":"","percent":0,"badge":"b","points":15,"unlocked":false,"almost":false,"time":0},
           {"set":10,"title":"Start","description":"Leave","progress":"","percent":0,"badge":"b","points":5,"unlocked":true,"almost":false,"time":1700000000},
           {"set":11,"title":"Arena","description":"Win","progress":"","percent":0,"badge":"b","points":10,"unlocked":true,"almost":false,"time":1700000500}]}
    """.trimIndent()

    @Test fun mainSetFirstThenSubsetsWithTheirOwnAchievements() {
        val sets = AchievementSets.parse(json)
        assertEquals("Castle Quest", sets.gameTitle)
        assertEquals(listOf(10, 11), sets.sets.map { it.id })
        assertEquals(3, sets.sets[0].achievements.size)
        assertEquals(listOf("Arena"), sets.sets[1].achievements.map { it.title })
        assertFalse(sets.sets[0].complete)
        assertTrue(sets.sets[1].complete)
        assertEquals(null, sets.sets[0].badge)
    }

    @Test fun groupsIntoAlmostThereLockedAndUnlocked() {
        val main = AchievementSets.parse(json).sets[0]
        assertEquals(listOf("Gems"), main.almostThere.map { it.title })
        assertEquals(listOf("Boss"), main.locked.map { it.title })
        assertEquals(listOf("Start"), main.earned.map { it.title })
    }

    @Test fun trackingComesBeforeAlmostThereAndLocked() {
        val main = AchievementSets.parse(json.replace("\"almost\":true", "\"almost\":true,\"tracked\":true")).sets[0]
        assertEquals(listOf("Gems"), main.tracking.map { it.title })
        assertEquals(emptyList<String>(), main.almostThere.map { it.title })
        assertEquals(listOf("Boss"), main.locked.map { it.title })
    }

    @Test fun fanfareIsAFewSecondsNearFullScaleAndEndsSilent() {
        val rate = PickedSound.SAMPLE_RATE
        val samples = SetCompleteSound.fanfareSamples(rate)
        assertTrue(samples.size in rate * 3..rate * 4)
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue(peak in Short.MAX_VALUE * 8 / 10..Short.MAX_VALUE)
        assertEquals(0, samples.first().toInt())
        assertTrue(abs(samples.last().toInt()) < 200)
    }

    @Test fun setCompleteSoundIsOnAtFullVolumeByDefault() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        assertTrue(SetCompleteSound.enabled(context))
        assertEquals(100, SetCompleteSound.volume(context))
        assertEquals(null, SetCompleteSound.customUri(context))
    }
}

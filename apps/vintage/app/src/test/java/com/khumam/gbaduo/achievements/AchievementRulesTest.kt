package com.khumam.gbaduo.achievements

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AchievementRulesTest {
    private val achievement = """{"ID":7,"Title":"Gems","Description":"8 gems","Points":5,"Flags":3,"MemAddr":"0xH00f35c=0_d0xH000010=24","Author":"someone"}"""

    @Test fun knowsTheRequestsThatBringRules() {
        assertTrue(AchievementRules.asksForThem("r=achievementsets&u=me&t=secret&m=abc"))
        assertTrue(AchievementRules.asksForThem("r=patch&u=me&t=secret&g=1"))
        assertFalse(AchievementRules.asksForThem("r=login2&u=me&p=secret"))
        assertFalse(AchievementRules.asksForThem(null))
    }

    @Test fun keepsTheConditionsOfEverySetAndNothingElse() {
        val text = AchievementRules.export("""{"Success":true,"User":"me","Token":"secret","GameId":355,"Title":"Castle Quest","ConsoleId":3,
            "Sets":[{"AchievementSetId":1,"Title":null,"Achievements":[$achievement],"Leaderboards":[{"ID":2,"Title":"Fast","Mem":"STA:0=1","Token":"secret"}]},
                    {"AchievementSetId":2,"Title":"Bonus","Achievements":[$achievement]}]}""")!!
        val json = JSONObject(text)
        assertEquals(355, json.getInt("GameId"))
        assertEquals(2, json.getJSONArray("Sets").length())
        assertEquals("0xH00f35c=0_d0xH000010=24", json.getJSONArray("Sets").getJSONObject(0).getJSONArray("Achievements").getJSONObject(0).getString("MemAddr"))
        assertEquals("STA:0=1", json.getJSONArray("Sets").getJSONObject(0).getJSONArray("Leaderboards").getJSONObject(0).getString("Mem"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("someone"))
    }

    @Test fun readsTheOlderAnswerToo() {
        val json = JSONObject(AchievementRules.export("""{"Success":true,"PatchData":{"ID":355,"Title":"Castle Quest","Achievements":[$achievement]}}""")!!)
        assertEquals("Castle Quest", json.getString("Title"))
        assertEquals(7, json.getJSONArray("Sets").getJSONObject(0).getJSONArray("Achievements").getJSONObject(0).getInt("ID"))
    }

    @Test fun nothingToKeepWithoutAchievements() {
        assertNull(AchievementRules.export("""{"Success":false,"Error":"Unknown game"}"""))
        assertNull(AchievementRules.export("""{"Success":true,"Sets":[{"Achievements":[]}]}"""))
        assertNull(AchievementRules.export("<html>"))
    }
}

package com.khumam.gbaduo.achievements

import org.json.JSONArray
import org.json.JSONObject

/**
 * What the running game's achievements check, from the answer rcheevos gets as a game starts: MemAddr is the condition, as
 * RetroAchievements writes it. Pure, so it can be tested without the native code.
 */
object AchievementRules {
    /** Whether [postData] asks for a game's achievements ("patch" is the older request). */
    fun asksForThem(postData: String?): Boolean = postData != null && REQUESTS.any { postData == "r=$it" || postData.startsWith("r=$it&") }

    /** The file to keep, or null when [answer] has no achievements. Only the fields named here go in, nothing about the account. */
    fun export(answer: String): String? {
        val root = runCatching { JSONObject(answer) }.getOrNull() ?: return null
        val old = root.optJSONObject("PatchData")
        val game = old ?: root
        val sets = root.optJSONArray("Sets") ?: JSONArray().apply { old?.let(::put) }
        val kept = JSONArray()
        for (i in 0 until sets.length()) {
            val set = sets.optJSONObject(i) ?: continue
            val achievements = pick(set.optJSONArray("Achievements"), ACHIEVEMENT)
            if (achievements.length() > 0) kept.put(pick(set, SET).put("Achievements", achievements).put("Leaderboards", pick(set.optJSONArray("Leaderboards"), LEADERBOARD)))
        }
        if (kept.length() == 0) return null
        return pick(game, GAME).put("Sets", kept).toString(2)
    }

    private fun pick(from: JSONObject, fields: List<String>) = JSONObject().apply { fields.forEach { if (from.has(it)) put(it, from.get(it)) } }

    private fun pick(from: JSONArray?, fields: List<String>) = JSONArray().apply {
        for (i in 0 until (from?.length() ?: 0)) from?.optJSONObject(i)?.let { put(pick(it, fields)) }
    }

    private val REQUESTS = listOf("achievementsets", "patch")
    private val GAME = listOf("GameId", "ID", "Title", "ConsoleId", "ConsoleID")
    private val SET = listOf("AchievementSetId", "GameId", "Title", "Type")
    private val ACHIEVEMENT = listOf("ID", "Title", "Description", "Points", "Type", "Flags", "MemAddr", "Modified", "Created")
    private val LEADERBOARD = listOf("ID", "Title", "Description", "Format", "Mem")
}

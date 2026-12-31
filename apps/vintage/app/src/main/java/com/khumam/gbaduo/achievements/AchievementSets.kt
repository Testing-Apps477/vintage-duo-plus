package com.khumam.gbaduo.achievements

import org.json.JSONObject

/**
 * The loaded game's achievements split into pages: the main set first, then each subset, as
 * achievements.c's achievementList gives them. Pure, so it can be tested without the native code.
 */
data class AchievementSets(
    val gameTitle: String,
    val gameImage: String?,
    val hardcore: Boolean,
    val sets: List<Set>,
) {
    data class Set(
        val id: Int,
        val title: String,
        val badge: String?,
        val total: Int,
        val unlocked: Int,
        val points: Int,
        val pointsUnlocked: Int,
        val achievements: List<Achievement>,
    ) {
        val complete: Boolean get() = total > 0 && unlocked >= total
        val tracking: List<Achievement> get() = achievements.filter { !it.unlocked && it.tracked }
        val almostThere: List<Achievement> get() = achievements.filter { !it.unlocked && !it.tracked && it.almost }
        val locked: List<Achievement> get() = achievements.filter { !it.unlocked && !it.tracked && !it.almost }
        /** Newest first. */
        val earned: List<Achievement> get() = achievements.filter { it.unlocked }.sortedByDescending { it.unlockTime }
    }

    data class Achievement(
        val title: String,
        val description: String,
        val progress: String,
        val percent: Float,
        val badge: String?,
        val points: Int,
        val unlocked: Boolean,
        val almost: Boolean,
        /** Its challenge is on now: its badge is in the corner of the game. */
        val tracked: Boolean,
        /** Epoch seconds; 0 when locked. */
        val unlockTime: Long,
    )

    companion object {
        fun parse(json: String): AchievementSets {
            val root = JSONObject(json)
            val all = root.optJSONArray("achievements")
            val bySet = LinkedHashMap<Int, MutableList<Achievement>>()
            for (i in 0 until (all?.length() ?: 0)) {
                val a = all!!.getJSONObject(i)
                bySet.getOrPut(a.optInt("set")) { mutableListOf() } += Achievement(
                    title = a.optString("title"),
                    description = a.optString("description"),
                    progress = a.optString("progress"),
                    percent = a.optDouble("percent", 0.0).toFloat(),
                    badge = a.optString("badge").ifBlank { null },
                    points = a.optInt("points"),
                    unlocked = a.optBoolean("unlocked"),
                    almost = a.optBoolean("almost"),
                    tracked = a.optBoolean("tracked"),
                    unlockTime = a.optLong("time"),
                )
            }
            val setsJson = root.optJSONArray("sets")
            val sets = (0 until (setsJson?.length() ?: 0)).map { i ->
                val s = setsJson!!.getJSONObject(i)
                val id = s.optInt("id")
                Set(
                    id = id,
                    title = s.optString("title"),
                    badge = s.optString("badge").ifBlank { null },
                    total = s.optInt("total"),
                    unlocked = s.optInt("unlocked"),
                    points = s.optInt("points"),
                    pointsUnlocked = s.optInt("pointsUnlocked"),
                    achievements = bySet[id].orEmpty(),
                )
            }.filter { it.total > 0 || it.achievements.isNotEmpty() }
            return AchievementSets(
                gameTitle = root.optString("game"),
                gameImage = root.optString("image").ifBlank { null },
                hardcore = root.optBoolean("hardcore"),
                sets = sets,
            )
        }
    }
}

package com.khumam.gbaduo.achievements

import android.content.Context
import java.util.Base64
import org.json.JSONObject

/** Stores only the successful login token, encrypted by Windows for this Windows account. */
class AchievementCredentials(context: Context) {
    private val prefs = context.getSharedPreferences("retroachievements", Context.MODE_PRIVATE)

    fun save(username: String, token: String) {
        val secret = JSONObject().put("username", username).put("token", token).toString().toByteArray()
        val sealed = desktop.Secrets.seal(secret) ?: return // not kept: signing in again next time
        prefs.edit().putString("session", Base64.getEncoder().encodeToString(sealed)).apply()
    }

    fun load(): Pair<String, String>? = prefs.getString("session", null)?.let { saved ->
        runCatching {
            JSONObject(String(desktop.Secrets.open(Base64.getDecoder().decode(saved))!!)).let { it.getString("username") to it.getString("token") }
        }.getOrElse { clear(); null }
    }

    fun clear() { prefs.edit().remove("session").apply() }

    companion object {
        /** What RetroAchievements is told this runs on. */
        val SYSTEM = "${System.getProperty("os.name")} ${System.getProperty("os.version")}"
    }
}

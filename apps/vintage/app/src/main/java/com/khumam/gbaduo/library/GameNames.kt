package com.khumam.gbaduo.library

import android.content.Context

/**
 * Names the player gave games, by ROM file name: the library shows them and the cover search looks them up, for games
 * whose file name finds no cover. Loaded into [GameTitle.custom] when the app starts and after each change.
 */
object GameNames {
    private const val PREFS = "game_names"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        GameTitle.custom = prefs(context).all.mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
    }

    fun get(context: Context, fileName: String): String? = prefs(context).getString(fileName, null)

    /** A blank [name] goes back to the name from the file. */
    fun set(context: Context, fileName: String, name: String?) {
        val clean = name?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        prefs(context).edit().apply { if (clean.isEmpty()) remove(fileName) else putString(fileName, clean) }.commit()
        load(context)
    }
}

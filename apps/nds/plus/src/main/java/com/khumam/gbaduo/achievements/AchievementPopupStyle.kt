package com.khumam.gbaduo.achievements

import android.content.Context

/**
 * Settings > RetroAchievements > Popup size and Popup opacity: how big the in-game
 * achievement popup is drawn, and how solid its dark panel is (the text and rim stay opaque).
 * Normal size and 70% opacity match the original look.
 */
object AchievementPopupStyle {
    private const val PREFS = "retroachievements"
    private const val KEY_SIZE = "popup_size"
    private const val KEY_OPACITY = "popup_opacity"

    enum class Size(val scale: Float, val displayName: String) {
        SMALL(0.85f, "Small"),
        NORMAL(1f, "Normal"),
        LARGE(1.25f, "Large"),
        EXTRA_LARGE(1.5f, "Extra large"),
    }

    /** Panel opacity choices, in percent. */
    val OPACITIES = listOf(50, 70, 85, 100)
    const val DEFAULT_OPACITY = 70

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun size(context: Context): Size =
        prefs(context).getString(KEY_SIZE, null)?.let { name -> Size.entries.firstOrNull { it.name == name } } ?: Size.NORMAL

    fun setSize(context: Context, size: Size) {
        prefs(context).edit().putString(KEY_SIZE, size.name).apply()
    }

    fun opacity(context: Context): Int =
        prefs(context).getInt(KEY_OPACITY, DEFAULT_OPACITY).coerceIn(OPACITIES.first(), 100)

    fun setOpacity(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_OPACITY, percent.coerceIn(OPACITIES.first(), 100)).apply()
    }

    /** The panel's alpha byte for [percent]. 70% gives 179, the original value. */
    fun alpha(percent: Int): Int = (percent.coerceIn(0, 100) * 255 + 50) / 100
}

package com.khumam.gbaduo.library.ui

import android.content.Context

/**
 * A colour theme for the library, the menus and the settings pages: every colour [Pixel] hands out. The game
 * picture is never tinted. [ink] stays dark and [cream] light in every theme, so text keeps its contrast.
 */
data class AppTheme(
    val id: String,
    val name: String,
    val cream: Int,
    val grid: Int,
    val ink: Int,
    val inkSoft: Int,
    val purple: Int,
    val purpleLight: Int,
    val purpleDark: Int,
    val lavender: Int,
    val yellow: Int,
    val yellowSoft: Int,
    val coral: Int,
    val pink: Int,
    val screen: Int,
    val mint: Int,
    val whiteSoft: Int,
    val onInk: Int,
    val onInkSoft: Int,
) {
    companion object {
        private fun c(hex: Long) = hex.toInt()

        val CLASSIC = AppTheme(
            "classic", "Classic grape", c(0xFFFDF6E1), 0x47D6C48C, c(0xFF241A45), c(0xFF4A3F6B),
            c(0xFF5B4B95), c(0xFF7B6BB5), c(0xFF3D2F6E), c(0xFFF1EEFB), c(0xFFF3C234), c(0xFFFFE9A3),
            c(0xFFF2707A), c(0xFFF25C8A), c(0xFFE4E1EA), c(0xFFA8E6B0), c(0xFFFFFDF7), c(0xFFF1EEFB), c(0xFFB3ABD3),
        )

        /** The grey console and its four face buttons. */
        val PS1 = AppTheme(
            "ps1", "PlayStation grey", c(0xFFEDECE8), 0x47B9B6AE, c(0xFF23232B), c(0xFF4B4B57),
            c(0xFF5E6170), c(0xFF8A8E9C), c(0xFF3B3E48), c(0xFFF5F5F2), c(0xFF9DB8F2), c(0xFFD6E2FB),
            c(0xFFEE7A80), c(0xFFE57FB5), c(0xFFDCDCDF), c(0xFF86D3B4), c(0xFFFDFDFB), c(0xFFF0F0F4), c(0xFFAEB0BC),
        )

        /** The North American console's greys and lavender buttons, with the PAL pad's red and green. */
        val SNES = AppTheme(
            "snes", "Super lavender", c(0xFFEFEEF4), 0x47B4B0C8, c(0xFF2A2740), c(0xFF514D6E),
            c(0xFF6F62A8), c(0xFF9488C9), c(0xFF4A3F80), c(0xFFF6F4FC), c(0xFFB7A9EE), c(0xFFDDD5FA),
            c(0xFFE0605A), c(0xFFE58AB0), c(0xFFDEDCE8), c(0xFF6CC48A), c(0xFFFDFCFF), c(0xFFF3F0FC), c(0xFFB6AED6),
        )

        /** Forest green, parchment and Triforce gold. */
        val ZELDA = AppTheme(
            "zelda", "Hyrule green", c(0xFFF4ECD2), 0x47B8A36A, c(0xFF1E2A17), c(0xFF475A3C),
            c(0xFF2F6B3A), c(0xFF4F8F58), c(0xFF1F4A27), c(0xFFF9F4E3), c(0xFFE3B43C), c(0xFFF4DC94),
            c(0xFFC8553D), c(0xFFD97A5C), c(0xFFE4DEC8), c(0xFF9CCB86), c(0xFFFFFCF2), c(0xFFF4EFDC), c(0xFFB5C4A4),
        )

        /** Cap red, coin yellow and overalls blue. */
        val MARIO = AppTheme(
            "mario", "Mushroom red", c(0xFFFFF4E0), 0x47E0B48C, c(0xFF2B1A0E), c(0xFF5A3E2A),
            c(0xFFC8302C), c(0xFFE0524E), c(0xFF8C1D1A), c(0xFFFFF8EC), c(0xFFFFC72C), c(0xFFFFE49A),
            c(0xFF5D9BE0), c(0xFFF08C8C), c(0xFFF0E6D2), c(0xFF5CC06A), c(0xFFFFFDF7), c(0xFFFFF1E6), c(0xFFE7B3A8),
        )

        /** The original handheld's four greens. */
        val POCKET = AppTheme(
            "pocket", "Pocket green", c(0xFFDCE6B6), 0x47809A40, c(0xFF0F380F), c(0xFF306230),
            c(0xFF306230), c(0xFF4F7F3F), c(0xFF1F4A1F), c(0xFFE8F0CC), c(0xFFA9C42A), c(0xFFCFE08A),
            c(0xFFB9CC6A), c(0xFF9DBA4E), c(0xFFCBD8A0), c(0xFF8FB84A), c(0xFFF2F7E0), c(0xFFE8F0CC), c(0xFFA9C08A),
        )

        /** Teal water and a tangerine accent. */
        val LAGOON = AppTheme(
            "lagoon", "Lagoon teal", c(0xFFEAF7F5), 0x4791C8C2, c(0xFF12333A), c(0xFF3A5E66),
            c(0xFF1F8F95), c(0xFF46B3B8), c(0xFF146268), c(0xFFF2FBFA), c(0xFFFFB86B), c(0xFFFFDDB5),
            c(0xFFF2707A), c(0xFFF49AC1), c(0xFFDDEEEC), c(0xFFA8E6CF), c(0xFFFCFFFE), c(0xFFE8F7F6), c(0xFF9FC4C7),
        )

        val ALL = listOf(CLASSIC, PS1, SNES, ZELDA, MARIO, POCKET, LAGOON)

        fun byId(id: String?): AppTheme = ALL.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/** How the library shows the games. */
enum class LibraryLayout(val id: String, val label: String) {
    /** One cartridge at a time on a sliding shelf. */
    SHELF("shelf", "Shelf"),
    /** A list of names beside the selected cartridge. */
    LIST("list", "List"),
    /** Every cartridge in rows. */
    GRID("grid", "Grid");

    companion object {
        fun byId(id: String?): LibraryLayout? = entries.firstOrNull { it.id == id }
    }
}

/** The look the player picked: theme, page background and library layout (SharedPreferences `appearance`). */
object Appearance {
    private const val PREFS = "appearance"
    private const val KEY_THEME = "theme"
    private const val KEY_PLAIN = "plain_background"
    private const val KEY_LAYOUT = "layout"

    /** Goes up whenever the theme or background changes, so open pages know to redraw. */
    var version = 0
        private set

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Applies the saved theme; the app calls it once at start. */
    fun load(context: Context) {
        val p = prefs(context)
        Pixel.theme = AppTheme.byId(p.getString(KEY_THEME, null))
        Pixel.plainBackground = p.getBoolean(KEY_PLAIN, false)
        version++
    }

    fun setTheme(context: Context, theme: AppTheme) {
        prefs(context).edit().putString(KEY_THEME, theme.id).apply()
        Pixel.theme = theme
        version++
    }

    fun setPlainBackground(context: Context, plain: Boolean) {
        prefs(context).edit().putBoolean(KEY_PLAIN, plain).apply()
        Pixel.plainBackground = plain
        version++
    }

    /** Older builds kept only list-or-shelf, in the library's own prefs. */
    fun layout(context: Context): LibraryLayout {
        LibraryLayout.byId(prefs(context).getString(KEY_LAYOUT, null))?.let { return it }
        val split = context.getSharedPreferences("library", Context.MODE_PRIVATE).getBoolean("view_split", false)
        return if (split) LibraryLayout.LIST else LibraryLayout.SHELF
    }

    fun setLayout(context: Context, layout: LibraryLayout) {
        prefs(context).edit().putString(KEY_LAYOUT, layout.id).apply()
    }
}

package com.khumam.gbaduo.controls

import android.content.Context
import com.khumam.gbaduo.emu.Console

/**
 * The saved [ControlScheme]s: SharedPreferences file `controls`. Key `scheme` is the global setup every console
 * uses; `scheme_<console id>` is a console's own profile, which, when the player turns it on, replaces the global
 * one for that console's games.
 */
object ControlPrefs {
    private const val PREFS = "controls"
    private const val KEY = "scheme"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(console: Console?) = if (console == null) KEY else "${KEY}_${console.id}"

    /** What [console]'s games play with: its own profile when it has one, else the global setup. Never throws. */
    fun load(context: Context, console: Console? = null): ControlScheme =
        console?.let { loadOwn(context, it) } ?: loadGlobal(context)

    fun loadGlobal(context: Context): ControlScheme =
        runCatching { ControlSchemeJson.decode(prefs(context).getString(KEY, null)) }.getOrDefault(ControlScheme.DEFAULT)

    /** [console]'s own profile, or null when it uses the global setup. */
    fun loadOwn(context: Context, console: Console): ControlScheme? {
        val json = prefs(context).getString(key(console), null) ?: return null
        return runCatching { ControlSchemeJson.decode(json, console) }.getOrNull() ?: ControlScheme.defaultFor(console)
    }

    fun hasOwn(context: Context, console: Console): Boolean = prefs(context).contains(key(console))

    /** [console] null saves the global setup. */
    fun save(context: Context, scheme: ControlScheme, console: Console? = null) {
        prefs(context).edit().putString(key(console), ControlSchemeJson.encode(scheme)).apply()
    }

    /** Gives [console] its own profile, starting from the global setup as that console plays it. */
    fun startOwn(context: Context, console: Console): ControlScheme {
        val scheme = loadGlobal(context).forConsole(console).onlyButtonsOf(console)
        save(context, scheme, console)
        return scheme
    }

    /** [console] goes back to the global setup. */
    fun dropOwn(context: Context, console: Console) {
        prefs(context).edit().remove(key(console)).apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }
}

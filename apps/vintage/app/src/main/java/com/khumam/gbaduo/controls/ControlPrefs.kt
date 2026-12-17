package com.khumam.gbaduo.controls

import android.content.Context
import com.khumam.gbaduo.emu.Console

/**
 * The saved [ControlScheme]s: SharedPreferences file `controls`. Key `scheme` is the global setup every console
 * uses; `scheme_<console id>` is a console's own profile, which, when the player turns it on, replaces the global
 * one for that console's games.
 *
 * A controller can have a setup of its own ([pad] is its [PadProfiles] id): the same keys, prefixed `pad_<id>_`.
 * A controller with no setup of its own plays with the one above ("Any controller").
 */
object ControlPrefs {
    private const val PREFS = "controls"
    private const val KEY = "scheme"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(console: Console?, pad: String? = null): String {
        val base = if (console == null) KEY else "${KEY}_${console.id}"
        return if (pad == null) base else "pad_${pad}_$base"
    }

    /**
     * What [console]'s games play with on [pad]: the pad's own setup when it has one, else Any controller's; within
     * that, the console's own profile when it has one, else the global setup. Never throws.
     */
    fun load(context: Context, console: Console? = null, pad: String? = null): ControlScheme {
        val use = pad?.takeIf { hasPad(context, it) }
        return console?.let { loadOwn(context, it, use) } ?: loadGlobal(context, use)
    }

    fun loadGlobal(context: Context, pad: String? = null): ControlScheme =
        runCatching { ControlSchemeJson.decode(prefs(context).getString(key(null, pad), null)) }.getOrDefault(ControlScheme.DEFAULT)

    /** [console]'s own profile, or null when it uses the global setup. */
    fun loadOwn(context: Context, console: Console, pad: String? = null): ControlScheme? {
        val json = prefs(context).getString(key(console, pad), null) ?: return null
        return runCatching { ControlSchemeJson.decode(json, console) }.getOrNull() ?: ControlScheme.defaultFor(console)
    }

    fun hasOwn(context: Context, console: Console, pad: String? = null): Boolean = prefs(context).contains(key(console, pad))

    /** [console] null saves the global setup. */
    fun save(context: Context, scheme: ControlScheme, console: Console? = null, pad: String? = null) {
        prefs(context).edit().putString(key(console, pad), ControlSchemeJson.encode(scheme)).apply()
    }

    /** Gives [console] its own profile, starting from the global setup as that console plays it. */
    fun startOwn(context: Context, console: Console, pad: String? = null): ControlScheme {
        val scheme = loadGlobal(context, pad).forConsole(console).onlyButtonsOf(console)
        save(context, scheme, console, pad)
        return scheme
    }

    /** [console] goes back to the global setup. */
    fun dropOwn(context: Context, console: Console, pad: String? = null) {
        prefs(context).edit().remove(key(console, pad)).apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    /** True when [pad] has a setup of its own. */
    fun hasPad(context: Context, pad: String): Boolean = prefs(context).contains(key(null, pad))

    /** Gives [pad] a setup of its own: a copy of Any controller's, console profiles included. */
    fun startPad(context: Context, pad: String) {
        val p = prefs(context)
        val edit = p.edit().putString(key(null, pad), ControlSchemeJson.encode(loadGlobal(context)))
        for (console in Console.entries) p.getString(key(console), null)?.let { edit.putString(key(console, pad), it) }
        edit.apply()
    }

    /** [pad] goes back to Any controller's setup. */
    fun dropPad(context: Context, pad: String) {
        val p = prefs(context)
        val edit = p.edit()
        for (k in p.all.keys) if (k.startsWith("pad_${pad}_")) edit.remove(k)
        edit.apply()
    }
}

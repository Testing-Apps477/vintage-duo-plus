package com.khumam.gbaduo.controls

import android.content.Context
import android.view.InputDevice

/**
 * The controllers the app knows by name, for their own setups in [ControlPrefs]. A controller is told apart by its
 * InputDevice descriptor, which stays the same when it reconnects (its device id doesn't). SharedPreferences file
 * `pads`: `ids` is every controller seen in the Controller settings, `name_<id>` what each calls itself.
 */
object PadProfiles {
    private const val PREFS = "pads"
    private const val IDS = "ids"

    data class Pad(val id: String, val name: String, val connected: Boolean)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** [device]'s id, or null for what isn't a controller (the touch screen, a virtual keyboard). */
    fun idOf(device: InputDevice?): String? {
        if (device == null || device.isVirtual) return null
        val pad = device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            device.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK
        if (!pad) return null
        return device.descriptor.filter { it.isLetterOrDigit() }.take(16).ifEmpty { null }
    }

    /** Remembers [device] by name, so its setup can be listed while it's away. Returns its id. */
    fun remember(context: Context, device: InputDevice): String? {
        val id = idOf(device) ?: return null
        val p = prefs(context)
        val ids = p.getStringSet(IDS, emptySet()).orEmpty()
        if (id !in ids || p.getString("name_$id", null) != device.name) {
            p.edit().putStringSet(IDS, ids + id).putString("name_$id", device.name).apply()
        }
        return id
    }

    fun name(context: Context, id: String): String = prefs(context).getString("name_$id", null) ?: "Controller"

    fun forget(context: Context, id: String) {
        val p = prefs(context)
        p.edit().putStringSet(IDS, p.getStringSet(IDS, emptySet()).orEmpty() - id).remove("name_$id").apply()
    }

    /** Controllers connected now (remembered as they're found), then the remembered ones that aren't, by name. */
    fun list(context: Context): List<Pad> {
        val connected = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }
            .mapNotNull { device -> remember(context, device)?.let { Pad(it, device.name, true) } }
            .distinctBy { it.id }
        val ids = connected.map { it.id }.toSet()
        val away = prefs(context).getStringSet(IDS, emptySet()).orEmpty().filter { it !in ids }
            .map { Pad(it, name(context, it), false) }
        return connected + away.sortedBy { it.name.lowercase() }
    }
}

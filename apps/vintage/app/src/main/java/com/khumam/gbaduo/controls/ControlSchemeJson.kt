package com.khumam.gbaduo.controls

import android.view.KeyEvent
import com.khumam.gbaduo.emu.GbaKeys
import org.json.JSONArray
import org.json.JSONObject

/**
 * The scheme as JSON, under a `builtin` profile so external controllers can add profiles
 * later. Pure. [decode] never throws: whatever is missing or invalid falls back to the
 * defaults, field by field.
 */
object ControlSchemeJson {
    private const val VERSION = 1
    private const val PROFILE = "builtin"

    private val BUTTON_NAMES = linkedMapOf(
        GbaKeys.A to "A", GbaKeys.B to "B", GbaKeys.X to "X", GbaKeys.Y to "Y", GbaKeys.L to "L", GbaKeys.R to "R",
        GbaKeys.START to "START", GbaKeys.SELECT to "SELECT",
        GbaKeys.UP to "UP", GbaKeys.DOWN to "DOWN", GbaKeys.LEFT to "LEFT", GbaKeys.RIGHT to "RIGHT",
        GbaKeys.L2 to "L2", GbaKeys.R2 to "R2",
    )

    /** Buttons a scheme may leave out: L2 and R2 (only a PS1 profile has them), and X and Y on a console without them. */
    private fun required(console: com.khumam.gbaduo.emu.Console?): Set<Int> =
        GAME_BUTTONS.filter { console == null || it and console.keyMask != 0 }.toSet()

    fun encode(scheme: ControlScheme): String {
        val buttons = JSONObject()
        for ((bit, name) in BUTTON_NAMES) scheme.buttons[bit]?.let { buttons.put(name, it) }
        val more = JSONObject()
        for ((bit, name) in BUTTON_NAMES) scheme.more[bit]?.let { more.put(name, JSONArray(it)) }
        val actions = JSONObject()
        for ((action, binding) in scheme.actions) {
            actions.put(action.name, JSONObject().put("key", binding.keyCode).put("hotkey", binding is Binding.WithHotkey))
        }
        val profile = JSONObject()
            .put("buttons", buttons)
            .put("more", more)
            .put("hotkey", scheme.hotkeyButton ?: JSONObject.NULL)
            .put("actions", actions)
            .put("ffMode", scheme.ffMode.name)
        return JSONObject().put("version", VERSION).put("profiles", JSONObject().put(PROFILE, profile)).toString()
    }

    /** [console] set reads a console's own profile: its defaults fill in, and buttons it doesn't have may be missing. */
    fun decode(json: String?, console: com.khumam.gbaduo.emu.Console? = null): ControlScheme {
        val default = console?.let { ControlScheme.defaultFor(it) } ?: ControlScheme.DEFAULT
        val profile = runCatching { JSONObject(json!!).getJSONObject("profiles").getJSONObject(PROFILE) }.getOrNull()
            ?: return default

        val buttons = decodeButtons(profile.optJSONObject("buttons"), required(console)) ?: default.buttons
        val more = decodeMore(profile.optJSONObject("more"), buttons)
        val hotkey = if (profile.has("hotkey") && !profile.isNull("hotkey")) {
            profile.optInt("hotkey", 0).takeIf { it > 0 && it != KeyEvent.KEYCODE_BACK }
        } else {
            null
        }
        val ffMode = FastForwardMode.values().firstOrNull { it.name == profile.optString("ffMode") } ?: default.ffMode
        val actions = if (profile.has("actions")) decodeActions(profile.optJSONObject("actions"), buttons.values + more.values.flatten(), hotkey) else default.actions
        return ControlScheme(buttons, hotkey, actions, ffMode, more)
    }

    private fun decodeButtons(json: JSONObject?, required: Set<Int>): Map<Int, Int>? {
        json ?: return null
        val out = linkedMapOf<Int, Int>()
        for ((bit, name) in BUTTON_NAMES) {
            val key = json.optInt(name, 0)
            if (key <= 0 || key == KeyEvent.KEYCODE_BACK) {
                if (bit in required) return null else continue
            }
            out[bit] = key
        }
        return if (out.values.toSet().size == out.size) out else null
    }

    /** The keys besides the first ones; whatever is already on something is left out. */
    private fun decodeMore(json: JSONObject?, buttons: Map<Int, Int>): Map<Int, List<Int>> {
        json ?: return emptyMap()
        val taken = buttons.values.toMutableSet()
        val out = linkedMapOf<Int, List<Int>>()
        for ((bit, name) in BUTTON_NAMES) {
            if (bit !in buttons) continue
            val saved = json.optJSONArray(name) ?: continue
            val keys = (0 until saved.length()).map { saved.optInt(it, 0) }.filter { it > 0 && it != KeyEvent.KEYCODE_BACK && taken.add(it) }
            if (keys.isNotEmpty()) out[bit] = keys
        }
        return out
    }

    /** Keeps only actions that obey the scheme's rules, so a hand-edited file can't make a key do two jobs. */
    private fun decodeActions(json: JSONObject?, gameKeys: List<Int>, hotkey: Int?): Map<HotkeyAction, Binding> {
        json ?: return emptyMap()
        val out = linkedMapOf<HotkeyAction, Binding>()
        val singles = mutableSetOf<Int>()
        val combos = mutableSetOf<Int>()
        for (action in HotkeyAction.values()) {
            val item = json.optJSONObject(action.name) ?: continue
            val key = item.optInt("key", 0)
            if (key <= 0 || key == KeyEvent.KEYCODE_BACK || key == hotkey) continue
            // Hotkey-only actions saved as a single key by an older build become hotkey + that key.
            if (item.optBoolean("hotkey", false) || action.hotkeyOnly) {
                if (hotkey != null && combos.add(key)) out[action] = Binding.WithHotkey(key)
            } else if (key !in gameKeys && singles.add(key)) {
                out[action] = Binding.Single(key)
            }
        }
        return out
    }
}

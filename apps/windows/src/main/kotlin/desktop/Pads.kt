package desktop

import android.content.Context
import org.json.JSONArray

/** The controllers seen before, as in the phone app's PadProfiles, so the setup of one can be changed while it is away. */
object Pads {
    private val prefs = AppFiles.context.getSharedPreferences("pads", Context.MODE_PRIVATE)
    private val ids: List<String> get() = prefs.getString("ids", null)?.let { JSONArray(it) }?.map { it.toString() }.orEmpty()

    fun remember(device: Pad.Device) {
        if (device.id in ids && prefs.getString("name_${device.id}", null) == device.name) return
        prefs.edit().putString("ids", JSONArray((ids + device.id).distinct()).toString())
            .putString("name_${device.id}", device.name).putString("kind_${device.id}", device.kind.name).apply()
    }

    fun forget(id: String) =
        prefs.edit().putString("ids", JSONArray(ids - id).toString()).putString("name_$id", null).putString("kind_$id", null).apply()

    fun kind(id: String): Pad.Kind = Pad.Kind.entries.firstOrNull { it.name == prefs.getString("kind_$id", null) } ?: Pad.Kind.XBOX

    /** Its name, with the end of its number when another one has the same name. */
    fun name(id: String): String {
        fun plain(id: String) = prefs.getString("name_$id", null) ?: "Controller"
        val name = plain(id)
        return if (ids.count { plain(it) == name } > 1) "$name (${id.takeLast(4)})" else name
    }

    /** The connected ones first. */
    fun all(): List<String> = Pad.connected.map { it.id }.distinct().let { here -> here + (ids - here.toSet()).sortedBy(::name) }
}

package desktop

import android.content.Context

/** Whether a picture that is the same as the last one is left out, so that frame generators only see real frames. */
object RepeatSettings {
    private fun prefs(context: Context) = context.getSharedPreferences("repeats", Context.MODE_PRIVATE)

    fun skip(context: Context): Boolean = prefs(context).getBoolean("skip", true)
    fun set(context: Context, on: Boolean) = prefs(context).edit().putBoolean("skip", on).apply()
}

package android.widget

import android.content.Context

/** A short message, shown the way the player shows its own (see desktop.Session). */
class Toast private constructor(private val text: String) {
    fun show() = show(text)

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        var show: (String) -> Unit = {}
        fun makeText(context: Context, text: CharSequence, length: Int) = Toast(text.toString())
    }
}

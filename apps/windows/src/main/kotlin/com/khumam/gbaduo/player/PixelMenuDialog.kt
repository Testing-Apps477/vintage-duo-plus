package com.khumam.gbaduo.player

import android.content.Context
import desktop.MenuPage

/** The phone app's menu window, as a page of the desktop player's own menu. */
class PixelMenuDialog(context: Context, private val title: String, private val items: List<Pair<String, () -> Unit>>, private val focusIndex: Int = 0) {
    private var onCancel: () -> Unit = {}

    fun setOnCancelListener(action: () -> Unit) { onCancel = action }

    fun show() = open(MenuPage(forPc(title), items.map { (text, action) -> forPc(text) to action }, focusIndex, onCancel))

    companion object {
        /** Set by the running player. */
        var open: (MenuPage) -> Unit = {}

        private fun forPc(text: String) = text.replace(" on the tablet", "").replace(" on the device", "").replace("fast tablet", "fast PC")
    }
}

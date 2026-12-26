package com.khumam.gbaduo.library.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The colours in use: the phone app's themes (AppTheme.kt). What is on screen follows a change at once. */
object Pixel {
    var theme by mutableStateOf(AppTheme.CLASSIC)
    var plainBackground by mutableStateOf(false)
}

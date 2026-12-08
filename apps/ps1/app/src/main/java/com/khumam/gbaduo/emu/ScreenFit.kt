package com.khumam.gbaduo.emu

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

data class ViewportSize(val width: Int, val height: Int)

/**
 * Where the game picture goes on the screen: its shape from [AspectRatio], optionally whole-number scaled.
 * [AspectRatio.ORIGINAL] is [originalShape]: the game's own pixel grid unless the caller says how the console showed it
 * (a SNES drew 256x224 onto a 4:3 TV, so its pixels were wider than tall).
 * [AspectRatio.STRETCH] fills the screen edge to edge, so its pixels are not square. With [integer] on it
 * rounds each axis down on its own, so it leaves thin bars where the screen isn't a whole multiple of the game.
 */
object ScreenFit {
    fun viewport(
        surfaceWidth: Int, surfaceHeight: Int, videoWidth: Int, videoHeight: Int,
        aspect: AspectRatio, integer: Boolean, originalShape: Float = videoWidth.toFloat() / videoHeight,
    ): ViewportSize {
        val shape = when (aspect) {
            AspectRatio.ORIGINAL -> originalShape
            AspectRatio.STRETCH -> surfaceWidth.toFloat() / surfaceHeight
            else -> aspect.ratio!!
        }
        // Largest box of that shape inside the surface.
        val box =
            if (surfaceWidth / shape <= surfaceHeight) ViewportSize(surfaceWidth, (surfaceWidth / shape).roundToInt())
            else ViewportSize((surfaceHeight * shape).roundToInt(), surfaceHeight)
        if (!integer) return box
        // Each axis on its own, so every game pixel is the same size even when the shape isn't the game's.
        val scaleX = maxOf(1, floor(box.width.toFloat() / videoWidth).toInt())
        val scaleY = maxOf(1, floor(box.height.toFloat() / videoHeight).toInt())
        return ViewportSize(videoWidth * scaleX, videoHeight * scaleY)
    }

    /**
     * Whole-number factor to draw the game at before shrinking it to [viewport]: the smallest one that is not
     * smaller than the viewport on either axis. Shrinking from it keeps every game pixel an even block.
     */
    fun prescale(viewport: ViewportSize, videoWidth: Int, videoHeight: Int): Int =
        maxOf(1, ceil(maxOf(viewport.width.toFloat() / videoWidth, viewport.height.toFloat() / videoHeight)).toInt())

    /**
     * The size to draw the game at before shrinking it to [viewport]: on each axis on its own, the smallest whole
     * multiple of the game that is not smaller than the viewport. A 512-wide SNES hi-res frame shown 4:3 needs far
     * fewer columns than rows, so one factor for both would draw a needlessly huge picture.
     */
    fun prescaleSize(viewport: ViewportSize, videoWidth: Int, videoHeight: Int): ViewportSize = ViewportSize(
        videoWidth * maxOf(1, ceil(viewport.width.toFloat() / videoWidth).toInt()),
        videoHeight * maxOf(1, ceil(viewport.height.toFloat() / videoHeight).toInt()),
    )

    /** True when [viewport] is a whole multiple of the game on both axes: nothing to even out. */
    fun isWholeNumber(viewport: ViewportSize, videoWidth: Int, videoHeight: Int): Boolean =
        viewport.width % videoWidth == 0 && viewport.height % videoHeight == 0
}

package desktop

/**
 * Finds the black border around an N64 game's picture. A TV hid the outermost lines of the picture, so games left them
 * out: Ocarina of Time has bars on the left, on the right and at the bottom, and others draw their own. Which lines, and
 * how many, is up to each game, so it is read off the pictures. A side is cut only after many pictures in a row have
 * the same straight black edge there, and given back at once when the game draws in it. Emu thread only.
 */
class BorderTrim {
    private class Side {
        var cut = 0
        private var next = 0
        private var seen = 0
        private var wanted = PICTURES

        /** [dark]: the black lines on this side of a picture. [straight]: what comes after them is a picture's edge. */
        fun look(dark: Int, straight: Boolean) {
            if (dark < cut) {
                // It was a dark scene, not a border: be surer the next time.
                cut = dark
                seen = 0
                wanted = minOf(wanted * 2, MOST_PICTURES)
            } else if (dark == cut || !straight) {
                seen = 0
            } else {
                next = if (seen == 0) dark else minOf(next, dark)
                if (++seen >= wanted) { cut = next; seen = 0 }
            }
        }
    }

    private val left = Side()
    private val top = Side()
    private val right = Side()
    private val bottom = Side()
    private var width = 0
    private var height = 0

    /** The part of the picture to show, after one more: [pixel] is its RGBA8888 at x, y (red in the low byte). */
    fun next(width: Int, height: Int, pixel: (x: Int, y: Int) -> Int): Part {
        if (width != this.width || height != this.height) {
            this.width = width
            this.height = height
            listOf(left, top, right, bottom).forEach { it.cut = 0 }
        }
        look(left, width, height) { line, along -> pixel(line, along) }
        look(right, width, height) { line, along -> pixel(width - 1 - line, along) }
        look(top, height, width) { line, along -> pixel(along, line) }
        look(bottom, height, width) { line, along -> pixel(along, height - 1 - line) }
        return Part(left.cut, top.cut, width - left.cut - right.cut, height - top.cut - bottom.cut)
    }

    private inline fun look(side: Side, across: Int, length: Int, pixel: (line: Int, along: Int) -> Int) {
        val most = across / WIDEST
        val step = maxOf(1, length / SAMPLES)
        var dark = 0
        while (dark <= most) {
            var along = step / 2
            while (along < length && !lit(pixel(dark, along))) along += step
            if (along < length) break
            dark++
        }
        // A dark scene, or a film's wide bars: it says nothing about the border.
        if (dark > most) return
        // A few lines in, as the first one can be blended with the border.
        val line = dark + maxOf(1, across / 240)
        var count = 0
        var along = step / 2
        while (along < length) { if (lit(pixel(line, along))) count++; along += step }
        side.look(dark, count * step >= length * 2 / 3)
    }

    private fun lit(value: Int) = value and 0xF8F8F8 != 0

    /** A part of a picture, in its pixels. */
    data class Part(val x: Int, val y: Int, val width: Int, val height: Int)

    private companion object {
        /** A side is at most this part of the picture: 20 of the N64's 240 lines. */
        const val WIDEST = 12
        const val SAMPLES = 160
        /** How many pictures in a row it takes, one or two seconds' worth; more after each mistake. */
        const val PICTURES = 30
        const val MOST_PICTURES = 960
    }
}

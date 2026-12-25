package com.khumam.gbaduo.emu

/**
 * Tells a game's scene from what it draws over it at a faster rate. Final Fantasy VII's battles move at 15 fps while
 * their menu, gauges and cursor change on the frames in between. Taking each of those pictures for a new frame, the
 * smoothing saw a 60 fps game whose scene stood still and then jumped.
 *
 * Call [tick] once per emulated frame with how much of the picture changed. Once the big changes have come at a steady
 * beat (every 2nd, 3rd or 4th frame) with only small ones between them, the small ones are [Kind.OVERLAY]. Until then, and for a
 * game without such a beat, every change is a [Kind.SCENE].
 */
class SceneBeat {
    enum class Kind { SAME, OVERLAY, SCENE }

    private val recent = FloatArray(BEATS * MAX_PERIOD)
    private var count = 0
    private var period = 0          // frames between two scene pictures; 0: no beat found
    private var since = 0           // frames since the last one
    private var level = 0f          // about how much one changes
    private var overdue = false     // the beat came without one: the game is running late, or its scene went still
    private var calm = 0f           // what little changed on that beat
    private var strikes = 0         // beats in a row with a big change in between
    private var struck = false
    private var quiet = 0           // frames in a row with no change

    fun reset() {
        count = 0
        period = 0
        since = 0
        overdue = false
        strikes = 0
        struck = false
        quiet = 0
    }

    fun tick(change: Float): Kind {
        recent[count % recent.size] = change
        count++
        quiet = if (change > 0f) 0 else quiet + 1
        if (quiet > QUIET) {
            reset()
            return Kind.SAME
        }
        if (period == 0) {
            findBeat()
            return if (change > 0f) Kind.SCENE else Kind.SAME
        }
        since++
        if (since < period && !overdue) {
            if (change <= 0f) return Kind.SAME
            if (change >= CUT) return scene(change)     // the whole picture: a cut, not a menu
            if (change >= level * SMALL) struck = true
            return Kind.OVERLAY
        }
        // On the beat, or past it and still waiting for the scene.
        if (change > 0f && change >= level * (if (overdue) SMALL else CALMER)) return scene(change)
        if (!overdue) {
            overdue = true
            calm = change
            return if (change > 0f) Kind.OVERLAY else Kind.SAME
        }
        if (since >= period * 2 - 1) {
            // It never came: the scene has gone still, or moves far less than it did. The next beat takes any change.
            level = calm
            since = -1
            overdue = false
        }
        return if (change > 0f) Kind.OVERLAY else Kind.SAME
    }

    private fun scene(change: Float): Kind {
        level += (change - level) * 0.5f
        since = 0
        overdue = false
        strikes = if (struck) strikes + 1 else 0
        struck = false
        // Big changes keep coming between the beats: the game draws faster now.
        if (strikes >= BEATS) reset()
        return Kind.SCENE
    }

    /** Looks for a beat that ends on this frame. */
    private fun findBeat() {
        for (p in 2..MAX_PERIOD) {
            if (count < p * BEATS) return
            var least = Float.MAX_VALUE
            var most = 0f
            var sum = 0f
            for (back in 0 until p * BEATS) {
                val change = recent[(count - 1 - back).mod(recent.size)]
                if (back % p == 0) {
                    least = minOf(least, change)
                    sum += change
                } else most = maxOf(most, change)
            }
            if (least > 0f && most < least * SMALL) {
                period = p
                since = 0
                level = sum / BEATS
                overdue = false
                strikes = 0
                struck = false
                return
            }
        }
    }

    private companion object {
        const val MAX_PERIOD = 4    // 15 fps
        const val BEATS = 3
        /** An overlay changes less than this much of what the scene does. */
        const val SMALL = 0.35f
        /** On the beat, a scene that suddenly moves less than before still counts down to this much of it. */
        const val CALMER = 0.12f
        const val CUT = 0.5f
        const val QUIET = 60
    }
}

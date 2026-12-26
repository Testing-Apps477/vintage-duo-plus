package com.khumam.gbaduo.player.singlescreen

import com.khumam.gbaduo.companion.WideMode
import com.khumam.gbaduo.emu.AspectRatio
import com.khumam.gbaduo.emu.ScreenFit
import com.khumam.gbaduo.emu.WideView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pixel geometry. Window size selects the layout; device names and native resolutions do not. */
internal object SingleScreenLayout {
    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float) {
        val right get() = x + width
        val bottom get() = y + height
    }

    /** [STICK]: the PSP's analog stick, beside its D-pad; the other consoles don't have it (see [arrange]'s `stick`). */
    enum class Control { DPAD, STICK, FACE, L, R, SELECT, START, MENU, QUICK_SAVE, QUICK_LOAD, FAST_FORWARD, THEME, SWAP }
    enum class Mode { PHONE_LANDSCAPE, PORTRAIT_STACK, EXPANDED_LANDSCAPE_STACK, EXPANDED_PORTRAIT_STACK }
    enum class ScreenMode {
        GAME_FIRST, COMPANION_FIRST, GAME_ONLY;
        fun next() = entries[(ordinal + 1) % entries.size]
    }
    data class Arrangement(val game: Rect, val companion: Rect, val controls: Map<Control, Rect>, val mode: Mode,
        val logo: Rect, val gameOnly: Boolean = false, val gameArea: Rect = game, val fill: Boolean = false,
        val borderless: Boolean = false)

    private val footerControls = listOf(Control.SWAP, Control.QUICK_SAVE, Control.SELECT, Control.MENU,
        Control.START, Control.QUICK_LOAD, Control.FAST_FORWARD)

    fun isExpandedWindow(width: Float, height: Float, density: Float): Boolean {
        val shortest = min(width, height).coerceAtLeast(1f)
        val shortestDp = shortest / density.coerceAtLeast(.1f)
        return shortestDp >= 600f || (shortestDp >= 480f && max(width, height) / shortest <= 1.6f)
    }

    fun arrange(width: Float, height: Float, density: Float, gameAspect: Float = 1.5f,
        portraitTopInset: Float = 0f, swapped: Boolean = false, gameOnly: Boolean = false,
        fill: Boolean = false, borderless: Boolean = false, joined: Boolean = false, stick: Boolean = false): Arrangement {
        val base = arrangeScreens(width, height, density, gameAspect, portraitTopInset, swapped, gameOnly, fill, borderless, joined)
        return if (stick && !fill) withStick(base, min(8f * density, height * .015f)) else base
    }

    /**
     * Makes room for the PSP's analog stick, without moving anything else but the D-pad. A window taller than wide has
     * it between the D-pad and the face buttons; a wide one has both in the left rail, the D-pad above, as on the PSP.
     * The logo gives up its place.
     */
    private fun withStick(base: Arrangement, gap: Float): Arrangement {
        val controls = LinkedHashMap(base.controls)
        val pad = base.controls.getValue(Control.DPAD)
        val centreY = pad.y + pad.height / 2
        fun square(cx: Float, cy: Float, size: Float) = Rect(cx - size / 2, cy - size / 2, size, size)
        if (base.mode == Mode.PORTRAIT_STACK || base.mode == Mode.EXPANDED_PORTRAIT_STACK) {
            val size = pad.width * .88f
            val left = square(pad.x + size / 2, centreY, size)
            val face = base.controls.getValue(Control.FACE)
            val room = face.x - left.right
            controls[Control.DPAD] = left
            controls[Control.STICK] = square(left.right + room / 2, centreY, min(room - gap * 2, size).coerceAtLeast(1f))
        } else {
            val theme = base.controls.getValue(Control.THEME)
            val top = if (theme.x < pad.right) theme.bottom + gap else base.gameArea.y + gap
            val bottom = base.controls.getValue(Control.L).y - gap
            val size = min(pad.width, (bottom - top - gap) / 2).coerceAtLeast(1f)
            val cx = pad.x + pad.width / 2
            val stickY = max(min(centreY, bottom - size / 2), top + size * 1.5f + gap)
            controls[Control.STICK] = square(cx, stickY, size)
            controls[Control.DPAD] = square(cx, stickY - size - gap, size)
        }
        return base.copy(controls = controls, logo = Rect(0f, 0f, 0f, 0f))
    }

    private fun arrangeScreens(width: Float, height: Float, density: Float, gameAspect: Float,
        portraitTopInset: Float, swapped: Boolean, gameOnly: Boolean,
        fill: Boolean, borderless: Boolean, joined: Boolean): Arrangement {
        val w = width.coerceAtLeast(1f)
        val topInset = if (width < height) portraitTopInset.coerceIn(0f, (height - 1f).coerceAtLeast(0f)) else 0f
        val h = (height - topInset).coerceAtLeast(1f)
        fun shifted(rect: Rect) = rect.copy(y = rect.y + topInset)
        val expanded = isExpandedWindow(width, height, density)
        val mode = when {
            width < height && expanded -> Mode.EXPANDED_PORTRAIT_STACK
            width < height -> Mode.PORTRAIT_STACK
            expanded -> Mode.EXPANDED_LANDSCAPE_STACK
            else -> Mode.PHONE_LANDSCAPE
        }
        val gap = min(8f * density, h * .015f)
        if (fill) return fillArrangement(w, h, density, gameAspect, swapped, gameOnly, mode, topInset, borderless, joined)
        // Joined: the two DS screens touch, as on the console (no gap between the stacked panes).
        val pairGap = if (joined) 0f else gap
        val footer = min(56f * density, h * .14f)
        val hit = min(48f * density, min(w * .135f, h * .16f))
        val firstAspect = if (swapped) 4f / 3f else gameAspect
        val secondAspect = if (swapped) gameAspect else 4f / 3f
        val stackedRatio = 1f / gameAspect + .75f
        val controls = LinkedHashMap<Control, Rect>()
        fun centered(control: Control, cx: Float, cy: Float, cw: Float, ch: Float = cw) {
            controls[control] = Rect((cx - cw / 2).coerceIn(0f, (w - cw).coerceAtLeast(0f)),
                (cy - ch / 2).coerceIn(0f, (h - ch).coerceAtLeast(0f)), cw, ch)
        }
        fun footerRow(cx: Float, availableWidth: Float) {
            val groupWidth = min(availableWidth, 392f * density)
            val buttonWidth = min(hit, groupWidth / (footerControls.size + .8f))
            val step = (groupWidth - buttonWidth) / (footerControls.size - 1)
            val start = cx - groupWidth / 2 + buttonWidth / 2
            footerControls.forEachIndexed { i, control -> centered(control, start + i * step, h - footer / 2, buttonWidth) }
        }
        val portrait = width < height
        var logo: Rect
        if (portrait) {
            val small = min(hit, w * .105f)
            val bottom = h - small / 2 - gap * .4f
            footerControls.forEachIndexed { i, control -> centered(control,
                w * (.08f + i * .84f / (footerControls.size - 1)), bottom, small) }
            val logoHeight = min(36f * density, h * .08f)
            val logoWidth = min(88f * density, w * .30f)
            logo = Rect((w - logoWidth) / 2, 0f, logoWidth, logoHeight)
        } else {
            val rail = w * if (expanded) .20f else .12f
            val logoWidth = min(88f * density, rail * .90f)
            logo = Rect((rail - logoWidth) / 2, h * if (expanded) .34f else .29f,
                logoWidth, min(36f * density, h * .09f))
        }
        if (gameOnly) {
            val game: Rect
            val gameArea: Rect
            if (portrait) {
                // Balance three separate zones above the fixed utility row.
                val playBottom = controls.getValue(Control.MENU).y - gap
                val controlHeight = min(260f * density, h * .46f)
                val screenBox = Rect(gap, gap, (w - gap * 2).coerceAtLeast(1f),
                    (playBottom * .48f - gap * 2).coerceAtLeast(1f))
                gameArea = screenBox
                val fitted = fit(screenBox, gameAspect)
                game = fitted.copy(y = screenBox.y + (screenBox.height - fitted.height) / 2)
                val small = min(hit, w * .105f)
                val body = controlHeight - small - gap
                val touch = min(hit, body * .27f)
                val pad = min(w * .36f, (body - touch) * .95f)
                val face = min(w * .28f, (body - touch) / 1.1f)
                val shoulderY = playBottom * .54f
                val centre = playBottom * .76f
                centered(Control.DPAD, w * .18f, centre, pad)
                centered(Control.FACE, w * .82f, centre, face * 1.2f, face * 1.1f)
                centered(Control.L, w * .13f, shoulderY, w * .23f, touch)
                centered(Control.R, w * .87f, shoulderY, w * .23f, touch)
                centered(Control.THEME, w / 2, shoulderY, touch)
                logo = logo.copy(y = centre - logo.height / 2)
            } else {
                val rail = w * if (expanded) .18f else .16f
                val screenBox = Rect(rail + gap * 2, gap, (w - rail * 2 - gap * 4).coerceAtLeast(1f),
                    (h - footer - gap * 2).coerceAtLeast(1f))
                gameArea = screenBox
                val fitted = fit(screenBox, gameAspect)
                game = fitted.copy(y = screenBox.y + (screenBox.height - fitted.height) / 2)
                val pad = min(rail * .90f, min(h * .38f, 144f * density))
                val faceWidth = min(rail * .90f, 132f * density)
                val faceHeight = faceWidth * 1.1f / 1.2f
                val handY = min(h * .62f, h - footer - gap - max(pad, faceHeight) / 2)
                centered(Control.DPAD, rail / 2, handY, pad)
                centered(Control.FACE, w - rail / 2, handY, faceWidth, faceHeight)
                centered(Control.THEME, rail / 2, h * .12f, hit)
                centered(Control.L, w * .06f, h - footer / 2, w * .105f, footer * .8f)
                centered(Control.R, w * .94f, h - footer / 2, w * .105f, footer * .8f)
                footerRow(w / 2, screenBox.width)
                val logoWidth = min(88f * density, rail * .90f)
                logo = Rect((rail - logoWidth) / 2, h * .29f, logoWidth, min(36f * density, h * .09f))
            }
            return Arrangement(shifted(game), Rect(0f, topInset, 0f, 0f),
                controls.mapValues { shifted(it.value) }, mode, shifted(logo), gameOnly = true, gameArea = shifted(gameArea))
        }
        val first: Rect
        val second: Rect
        var gameArea: Rect? = null
        when (mode) {
            Mode.PHONE_LANDSCAPE -> {
                val leftRail = w * .12f
                // Controls retain their positions while the swapped frames reclaim unused width.
                val smallRatio = max(.75f, 1f / gameAspect)
                val screenHeightLimit = (h - footer - gap * 3 - min(56f * density, h * .16f)).coerceAtLeast(1f)
                val controlWidth = min(w * .345f,
                    screenHeightLimit / smallRatio)
                val controlBox = Rect(w - gap - controlWidth, gap, controlWidth, controlWidth * smallRatio)
                val baselineBox = Rect(leftRail + gap, gap, controlBox.x - leftRail - gap * 3, h - footer - gap * 2)
                fun frames(primaryAspect: Float, secondaryAspect: Float): Triple<Rect, Rect, Rect> {
                    val extraWidth = (baselineBox.width - baselineBox.height * primaryAspect).coerceAtLeast(0f)
                    val secondaryWidth = min(controlWidth + extraWidth, screenHeightLimit * secondaryAspect)
                    val secondaryBox = Rect(w - gap - secondaryWidth, gap, secondaryWidth, secondaryWidth / secondaryAspect)
                    val primaryBox = Rect(leftRail + gap, gap, secondaryBox.x - leftRail - gap * 3, h - footer - gap * 2)
                    val fitted = fit(primaryBox, primaryAspect)
                    val primary = fitted.copy(x = primaryBox.right - fitted.width)
                    val centeredPrimary = primary.copy(y = primaryBox.y + (primaryBox.height - primary.height) / 2)
                    return Triple(centeredPrimary, fit(secondaryBox, secondaryAspect).copy(y = centeredPrimary.y), primaryBox)
                }
                val normalFrames = frames(gameAspect, 4f / 3f)
                val swappedFrames = frames(4f / 3f, gameAspect)
                val selected = if (swapped) swappedFrames else normalFrames
                first = selected.first
                second = selected.second
                // Only the primary pane has spare width isolated from the touch controls.
                gameArea = if (swapped) selected.second else selected.third
                // Keep one portrait-style A/B cluster in both screen orders.
                // Its lower-left button can use the empty space beside R.
                val faceTop = max(normalFrames.second.bottom, swappedFrames.second.bottom) + gap
                val faceScale = min(110f * density, leftRail * .95f)
                val faceHeight = min(faceScale * 1.1f, (h - gap - faceTop).coerceAtLeast(1f))
                val faceWidth = faceHeight * 1.2f / 1.1f
                val pad = min(h * .44f, leftRail * .90f)
                centered(Control.DPAD, leftRail / 2, h * .64f, pad)
                controls[Control.FACE] = Rect(controlBox.x + (controlBox.width - faceWidth) / 2,
                    faceTop, faceWidth, faceHeight)
                centered(Control.THEME, leftRail / 2, h * .12f, hit)
                centered(Control.L, w * .06f, h - footer / 2, w * .105f, footer * .8f)
                centered(Control.R, w * .94f, h - footer / 2, w * .105f, footer * .8f)
                footerRow(baselineBox.x + baselineBox.width / 2, baselineBox.width)
            }
            Mode.EXPANDED_LANDSCAPE_STACK -> {
                val rail = w * .20f
                val columnWidth = w - rail * 2 - gap * 4
                val screenHeight = h - footer - gap * 3
                val paneWidth = min(columnWidth, screenHeight / stackedRatio)
                val top = gap + (screenHeight - paneWidth * stackedRatio) / 2
                first = Rect((w - paneWidth) / 2, top, paneWidth, paneWidth / firstAspect)
                second = Rect(first.x, first.bottom + pairGap, paneWidth, paneWidth / secondAspect)
                val pad = min(rail * .90f, min(h * .28f, 144f * density))
                val face = min(rail * .42f, h * .18f)
                val handY = min(h * .68f, h - footer * .9f - gap - pad / 2)
                centered(Control.DPAD, rail / 2, handY, pad)
                val faceTop = handY - face / 2
                controls[Control.FACE] = Rect(w - rail / 2 - face, faceTop, face * 2,
                    face * 2 * 1.1f / 1.2f)
                centered(Control.THEME, w - rail / 2, h * .38f, hit)
                centered(Control.L, w * .06f, h - footer / 2, w * .105f, footer * .8f)
                centered(Control.R, w * .94f, h - footer / 2, w * .105f, footer * .8f)
                footerRow(w / 2, columnWidth)
            }
            Mode.PORTRAIT_STACK, Mode.EXPANDED_PORTRAIT_STACK -> {
                val controlHeight = min(260f * density, h * .46f)
                val paneWidth = min(w - gap * 2, (h - controlHeight - gap * 3) / stackedRatio)
                first = Rect((w - paneWidth) / 2, gap, paneWidth, paneWidth / firstAspect)
                second = Rect(first.x, first.bottom + pairGap, paneWidth, paneWidth / secondAspect)
                val top = second.bottom + gap
                val room = h - top
                val small = min(hit, w * .105f)
                val body = room - small - gap
                val touch = min(hit, body * .27f)
                val pad = min(w * .36f, (body - touch) * .95f)
                val face = min(w * .28f, (body - touch) / 1.1f)
                val centre = top + touch + (body - touch) / 2
                centered(Control.DPAD, w * .18f, centre, pad)
                centered(Control.FACE, w * .82f, centre, face * 1.2f, face * 1.1f)
                centered(Control.L, w * .13f, top + touch / 2, w * .23f, touch)
                centered(Control.R, w * .87f, top + touch / 2, w * .23f, touch)
                centered(Control.THEME, w / 2, top + touch / 2, touch)
                logo = logo.copy(y = centre - logo.height / 2)
            }
        }
        val game = if (swapped) second else first
        return Arrangement(shifted(game), shifted(if (swapped) first else second),
            controls.mapValues { shifted(it.value) }, mode, shifted(logo), gameArea = shifted(gameArea ?: game))
    }

    /**
     * Touch controls hidden: the screens take the whole window above one slim bar that keeps
     * only Menu and Swap. Hidden controls get empty rects and are not shown by the host.
     *
     * Borderless: no bar and no gaps. The screens take every pixel of the window and Menu and
     * Swap float as small buttons in the bottom corners of the companion, or of the window
     * when the game is shown alone.
     *
     * Joined (both frames show DS screens): the two screens touch, as big as they fit, one above the other or side
     * by side, whichever is bigger, centred in the window.
     */
    private fun fillArrangement(w: Float, h: Float, density: Float, gameAspect: Float, swapped: Boolean,
        gameOnly: Boolean, mode: Mode, topInset: Float, borderless: Boolean = false, joined: Boolean = false): Arrangement {
        val gap = if (borderless) 0f else min(2f * density, h * .004f)
        val bar = if (borderless) 0f else min(40f * density, h * .07f)
        val area = Rect(0f, 0f, w, (h - bar).coerceAtLeast(1f))
        val controls = LinkedHashMap<Control, Rect>()
        Control.entries.forEach { controls[it] = Rect(0f, 0f, 0f, 0f) }
        if (!borderless) {
            val buttonWidth = min(bar * 2.2f, w * .3f)
            val margin = min(8f * density, w * .02f)
            controls[Control.MENU] = Rect(margin, area.bottom, buttonWidth, bar)
            controls[Control.SWAP] = Rect(w - margin - buttonWidth, area.bottom, buttonWidth, bar)
        }
        val game: Rect
        val gameArea: Rect
        var companion = Rect(0f, 0f, 0f, 0f)
        if (gameOnly) {
            val fitted = fit(area, gameAspect)
            game = fitted.copy(y = area.y + (area.height - fitted.height) / 2)
            gameArea = area
        } else if (joined) {
            val stackedWidth = min(area.width, area.height / 2 * gameAspect)
            val sideWidth = min(area.width / 2, area.height * gameAspect)
            val paneWidth = max(stackedWidth, sideWidth)
            val paneHeight = paneWidth / gameAspect
            val first: Rect
            val second: Rect
            if (stackedWidth >= sideWidth) {
                val x = (area.width - paneWidth) / 2
                val y = (area.height - paneHeight * 2) / 2
                first = Rect(x, y, paneWidth, paneHeight)
                second = Rect(x, y + paneHeight, paneWidth, paneHeight)
            } else {
                val x = (area.width - paneWidth * 2) / 2
                val y = (area.height - paneHeight) / 2
                first = Rect(x, y, paneWidth, paneHeight)
                second = Rect(x + paneWidth, y, paneWidth, paneHeight)
            }
            game = if (swapped) second else first
            gameArea = game
            companion = if (swapped) first else second
        } else if (w < h) {
            // Stacked: the game spans the width, the companion takes every row left over.
            val gameHeight = min(w / gameAspect, area.height * .6f)
            val companionHeight = (area.height - gameHeight - gap).coerceAtLeast(1f)
            val gameY = if (swapped) companionHeight + gap else 0f
            gameArea = Rect(0f, gameY, w, gameHeight)
            game = fit(gameArea, gameAspect)
            companion = Rect(0f, if (swapped) 0f else gameHeight + gap, w, companionHeight)
        } else {
            // Side by side: the game takes about half the width so the companion never shrinks.
            val gameWidth = min(area.height * gameAspect, w * .52f)
            val companionWidth = (w - gameWidth - gap).coerceAtLeast(1f)
            val gameX = if (swapped) companionWidth + gap else 0f
            gameArea = Rect(gameX, 0f, gameWidth, area.height)
            val fitted = fit(gameArea, gameAspect)
            game = fitted.copy(y = (area.height - fitted.height) / 2)
            companion = Rect(if (swapped) 0f else gameWidth + gap, 0f, companionWidth, area.height)
        }
        if (borderless) {
            // Float over the companion so the game stays clear; alone, the game shares the window corners.
            val host = if (gameOnly || companion.width <= 0f) area else companion
            val buttonHeight = min(40f * density, min(host.height * .2f, h * .09f))
            val buttonWidth = min(buttonHeight * 1.9f, host.width * .3f)
            val margin = min(6f * density, min(host.width, host.height) * .02f)
            val y = host.bottom - margin - buttonHeight
            controls[Control.MENU] = Rect(host.x + margin, y, buttonWidth, buttonHeight)
            controls[Control.SWAP] = Rect(host.right - margin - buttonWidth, y, buttonWidth, buttonHeight)
        }
        fun shifted(rect: Rect) = rect.copy(y = rect.y + topInset)
        return Arrangement(shifted(game), shifted(companion), controls.mapValues { (_, r) ->
            if (r.width > 0f) shifted(r) else r }, mode, Rect(0f, 0f, 0f, 0f), gameOnly = gameOnly,
            gameArea = shifted(gameArea), fill = true, borderless = borderless)
    }

    /** Fit the upstream display options inside this pane, without moving the controls or companion. */
    fun withDisplayOptions(base: Arrangement, nativeWidth: Int, nativeHeight: Int, chosenAspect: AspectRatio,
        integer: Boolean, wide: Boolean, originalShape: Float = nativeWidth.toFloat() / nativeHeight): Arrangement {
        // Square pixels is a SNES/NES choice; a handheld's own grid already is one.
        val aspect = AspectRatio.forConsole(chosenAspect, com.khumam.gbaduo.emu.Console.current)
        val gba = nativeWidth == WideView.FRAME_WIDTH && nativeHeight == WideView.FRAME_HEIGHT
        val enabledWide = wide && gba
        if (aspect == AspectRatio.ORIGINAL && !integer && !enabledWide) return base
        val area = base.gameArea
        val width = area.width.roundToInt().coerceAtLeast(1)
        val height = area.height.roundToInt().coerceAtLeast(1)
        val videoWidth = if (gba) WideView.wantedSize(if (enabledWide) WideMode.WIDE else WideMode.OFF, true, width, height, integer).width
            else nativeWidth
        // Upstream Wide view paints square pixels; explicit aspect overrides resume when it closes.
        val effectiveAspect = if (enabledWide && videoWidth > nativeWidth) AspectRatio.ORIGINAL else aspect
        val viewport = ScreenFit.viewport(width, height, videoWidth, nativeHeight, effectiveAspect, integer,
            if (videoWidth == nativeWidth) originalShape else videoWidth.toFloat() / nativeHeight)
        // Very small split panes may be smaller than one native pixel scale. Keep the
        // surface within its pane; GameView handles the upstream integer viewport inside it.
        val w = min(area.width, viewport.width.toFloat())
        val h = min(area.height, viewport.height.toFloat())
        return base.copy(game = Rect(area.x + (area.width - w) / 2, area.y + (area.height - h) / 2, w, h))
    }

    private fun fit(box: Rect, aspect: Float): Rect {
        val w = min(box.width, box.height * aspect)
        return Rect(box.x + (box.width - w) / 2, box.y, w, w / aspect)
    }
}
